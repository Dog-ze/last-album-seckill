package com.album.last.waitlist.service;

import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityStatus;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupCause;
import com.album.last.order.followup.OrderFollowupTaskRecorder;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistStatus;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@AllArgsConstructor
public class WaitlistFulfillmentService {

    private static final int PAYMENT_TIMEOUT_MINUTES = com.album.last.common.PaymentPolicy.TIMEOUT_MINUTES;

    private final WaitlistEntryRepository waitlistEntryRepository;
    private final OrderRepository orderRepository;
    private final OrderFollowupTaskRecorder taskRecorder;
    private final NotificationService notificationService;
    private final AlbumRepository albumRepository;
    private final ActivityRepository activityRepository;

    public void enqueueAfterExpired(OrderEntity closedOrder) {
        taskRecorder.recordDeferred(closedOrder, OrderFollowupCause.PAYMENT_TIMEOUT);
    }

    public void enqueueAfterCancelled(OrderEntity order) {
        taskRecorder.recordDeferred(order, OrderFollowupCause.USER_CANCELLED);
    }

    public void enqueueAfterRefunded(OrderEntity order) {
        taskRecorder.recordDeferred(order, OrderFollowupCause.REFUNDED);
    }

    /**
     * 付款超时后调用。
     *
     * 如果原订单是候补订单，对应候补状态改为 EXPIRED。
     */
    public void fulfillAfterOrderClosed(
            OrderEntity closedOrder,
            LocalDateTime now
    ) {
        updateOriginalWaitlist(
                closedOrder,
                now,
                WaitlistStatus.OFFERED,
                WaitlistStatus.EXPIRED
        );

        fulfillNextOrReleaseStock(closedOrder, now);
    }

    /**
     * 用户主动取消待付款订单后调用。
     *
     * 如果原订单是候补订单，对应候补状态改为 CANCELLED。
     */
    public void fulfillAfterOrderCancelled(
            OrderEntity cancelledOrder,
            LocalDateTime now
    ) {
        updateOriginalWaitlist(
                cancelledOrder,
                cancelledOrder.getClosedAt() != null ? cancelledOrder.getClosedAt() : now,
                WaitlistStatus.OFFERED,
                WaitlistStatus.CANCELLED
        );

        fulfillNextOrReleaseStock(cancelledOrder, now);
    }

    /**
     * 更新原订单关联的候补记录。
     */
    private void updateOriginalWaitlist(
            OrderEntity order,
            LocalDateTime now,
            WaitlistStatus expectedStatus,
            WaitlistStatus targetStatus
    ) {
        if (order.getSource() != OrderSource.WAITLIST) {
            return;
        }

        WaitlistEntryEntity entry = waitlistEntryRepository
                .findByOrderId(order.getId())
                .orElseThrow(() -> new IllegalStateException(
                        "候补订单缺少对应的候补记录"
                ));

        if (entry.getStatus() != expectedStatus) {
            throw new IllegalStateException(
                    "候补订单对应的候补状态不正确"
            );
        }

        entry.setStatus(targetStatus);

        if (targetStatus == WaitlistStatus.EXPIRED) {
            entry.setExpiredAt(now);
        }

        if (targetStatus == WaitlistStatus.CANCELLED) {
            entry.setCancelledAt(now);
        }

        waitlistEntryRepository.save(entry);
    }

    /**
     * 活动仍在售时递补；不在售或没有候补用户时记录库存释放任务。
     */
    private void fulfillNextOrReleaseStock(
            OrderEntity closedOrder,
            LocalDateTime now
    ) {
        ActivityEntity activity = activityRepository.findByIdForUpdate(closedOrder.getActivityId())
                .orElseThrow(() -> new IllegalStateException("活动不存在"));
        // 获取活动锁可能发生等待，取得锁后重新确认实际时间。
        if (!canOfferWaitlist(activity, LocalDateTime.now())) {
            taskRecorder.record(closedOrder, null);
            return;
        }
        WaitlistEntryEntity nextEntry = waitlistEntryRepository
                .findFirstByActivityIdAndStatusOrderByJoinedAtAsc(
                        closedOrder.getActivityId(),
                        WaitlistStatus.WAITING
                )
                .orElse(null);

        if (nextEntry == null) {
            taskRecorder.record(closedOrder, null);
            return;
        }

        // 等待候补记录的行锁也可能跨过活动结束时间。
        if (!canOfferWaitlist(activity, LocalDateTime.now())) {
            taskRecorder.record(closedOrder, null);
            return;
        }

        OrderEntity nextOrder = createWaitlistOrder(
                closedOrder,
                nextEntry.getUserId(),
                now
        );

        OrderEntity savedOrder = orderRepository.saveAndFlush(nextOrder);

        nextEntry.setStatus(WaitlistStatus.OFFERED);
        nextEntry.setOfferedAt(now);
        nextEntry.setOrderId(savedOrder.getId());
        waitlistEntryRepository.save(nextEntry);

        taskRecorder.record(closedOrder, savedOrder);

        AlbumEntity album = albumRepository
                .findById(savedOrder.getAlbumId())
                .orElse(null);

        String albumName = album == null ? "限量专辑" : album.getName();

        notificationService.createWaitlistOfferedNotice(
                nextEntry.getUserId(),
                albumName,
                savedOrder.getPaymentDeadline()
        );
    }

    /**
     * 根据原订单快照，为候补用户创建新的待付款订单。
     */
    private OrderEntity createWaitlistOrder(
            OrderEntity originalOrder,
            Long userId,
            LocalDateTime now
    ) {
        OrderEntity order = new OrderEntity();

        order.setOrderNo(generateOrderNo());
        order.setActivityId(originalOrder.getActivityId());
        order.setUserId(userId);
        order.setMerchantId(originalOrder.getMerchantId());
        order.setAlbumId(originalOrder.getAlbumId());
        order.setUnitPrice(originalOrder.getUnitPrice());
        order.setQuantity(1);
        order.setTotalAmount(originalOrder.getUnitPrice());
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setSource(OrderSource.WAITLIST);
        order.setPaymentDeadline(now.plusMinutes(PAYMENT_TIMEOUT_MINUTES));

        return order;
    }

    /**
     * 退款后调用。
     *
     * 如果原订单是候补订单，对应候补状态改为 REFUNDED。
     */
    public void fulfillAfterOrderRefunded(
            OrderEntity refundedOrder,
            LocalDateTime now
    ) {
        updateOriginalWaitlist(
                refundedOrder,
                now,
                WaitlistStatus.FULFILLED,
                WaitlistStatus.REFUNDED
        );

        fulfillNextOrReleaseStock(refundedOrder, now);
    }

    /** 允许递补的时间范围为 [开售时间, 结束时间)。 */
    private boolean canOfferWaitlist(ActivityEntity activity, LocalDateTime checkedAt) {
        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            return false;
        }
        LocalDateTime start = activity.getSaleStartTime();
        LocalDateTime end = activity.getSaleEndTime();
        return start != null && end != null
                && !checkedAt.isBefore(start) && checkedAt.isBefore(end);
    }

    private String generateOrderNo() {
        return "ALB"
                + System.currentTimeMillis()
                + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .substring(0, 10);
    }
}
