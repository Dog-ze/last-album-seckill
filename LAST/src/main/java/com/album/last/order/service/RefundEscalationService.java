package com.album.last.order.service;

import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundActorType;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestEventEntity;
import com.album.last.order.refund.RefundRequestEventEntity.EventType;
import com.album.last.order.refund.RefundRequestEventRepository;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.merchant.MerchantRepository;
import com.album.last.notification.service.NotificationService;
import com.album.last.user.UserRepository;
import com.album.last.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class RefundEscalationService {
    private final OrderRepository orders;
    private final RefundRequestRepository requests;
    private final RefundRequestEventRepository events;

    private final MerchantRepository merchants;
    private final UserRepository users;
    private final NotificationService notifications;

    public enum Eligibility {
        WAITING_MERCHANT, CAN_INTERVENE, CAN_APPEAL, APPEAL_EXPIRED, PLATFORM_REVIEW, UNAVAILABLE
    }

    public record RefundAction(Long requestId, Eligibility eligibility, LocalDateTime eligibleAt,
                               LocalDateTime appealDeadline, String merchantRejectionReason) {}

    @Transactional(readOnly = true)
    public RefundAction getAction(Long fanId, Long orderId) {
        if (orderId == null) return null;
        var order = orders.findByIdAndUserId(orderId, fanId).orElse(null);
        if (order == null) return null;
        return requests.findFirstByOrderIdOrderByIdDesc(orderId)
                .filter(r -> fanId.equals(r.getFanId()) && order.getMerchantId().equals(r.getMerchantId()))
                .map(request -> action(order.getStatus(), request, LocalDateTime.now()))
                .orElse(null);
    }

    @Transactional
    public RefundAction apply(Long fanId, Long orderId, Long expectedRequestId) {
        if (orderId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请从对应订单进入平台咨询");
        var order = orders.findByIdForUpdate(orderId)
                .filter(o -> fanId.equals(o.getUserId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到订单"));
        var request = requests.findFirstByOrderIdOrderByIdDesc(orderId)
                .flatMap(r -> requests.findByIdForUpdate(r.getId()))
                .filter(r -> fanId.equals(r.getFanId()) && order.getMerchantId().equals(r.getMerchantId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到退款申请"));
        if (expectedRequestId != null && !expectedRequestId.equals(request.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "退款申请已变更，请刷新后重试");
        }
        var now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        var currentAction = action(order.getStatus(), request, now);
        switch (currentAction.eligibility()) {
            case PLATFORM_REVIEW -> { return currentAction; }
            case WAITING_MERCHANT -> throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "退款申请满 72 小时后才能申请平台介入");
            case APPEAL_EXPIRED -> throw new ResponseStatusException(HttpStatus.CONFLICT, "退款申诉期已结束");
            case UNAVAILABLE -> throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "当前退款无法申请平台审核");
            case CAN_INTERVENE, CAN_APPEAL -> { }
        }
        var merchant = merchants.findById(order.getMerchantId()).orElseThrow();
        var admins = users.findByRoleAndEnabledTrue(UserRole.ADMIN);
        if (admins.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "暂无可接收申请的管理员，请稍后重试");

        boolean appeal = currentAction.eligibility() == Eligibility.CAN_APPEAL;
        request.setStatus(RefundRequestStatus.PLATFORM_REVIEW);
        var event = new RefundRequestEventEntity();
        event.setRefundRequestId(request.getId());
        event.setEventType(EventType.APPEALED);
        event.setEventKey(EventType.APPEALED.name());
        event.setActorType(RefundActorType.FAN);
        event.setActorUserId(fanId);
        event.setNote(appeal ? "用户对商家拒绝结果申请平台复核" : "用户通过订单客服申请平台介入");
        event.setCreatedAt(now);
        events.save(event);
        String subject = "订单 " + order.getOrderNo() + " 的退款申请";
        notifications.createRefundTransfer(merchant.getUserId(), subject + "已由平台接手审核。");
        String actionText = appeal ? "平台复核" : "平台介入";
        for (var admin : admins) {
            notifications.createRefundTransfer(admin.getId(), subject + "已申请" + actionText + "，请在退款待办中审核。");
        }
        return action(order.getStatus(), request, now);
    }

    private static RefundAction action(OrderStatus orderStatus, RefundRequestEntity request, LocalDateTime now) {
        Eligibility eligibility = orderStatus != OrderStatus.PAID ? Eligibility.UNAVAILABLE : switch (request.getStatus()) {
            case PENDING_MERCHANT -> now.isBefore(request.getExpireAt())
                    ? Eligibility.WAITING_MERCHANT : Eligibility.CAN_INTERVENE;
            case MERCHANT_REJECTED -> request.getReviewUntil() == null ? Eligibility.UNAVAILABLE
                    : now.isBefore(request.getReviewUntil()) ? Eligibility.CAN_APPEAL : Eligibility.APPEAL_EXPIRED;
            case PLATFORM_REVIEW -> Eligibility.PLATFORM_REVIEW;
            default -> Eligibility.UNAVAILABLE;
        };
        boolean merchantRejected = request.getStatus() == RefundRequestStatus.MERCHANT_REJECTED;
        return new RefundAction(request.getId(), eligibility,
                request.getStatus() == RefundRequestStatus.PENDING_MERCHANT ? request.getExpireAt() : null,
                merchantRejected ? request.getReviewUntil() : null,
                merchantRejected ? request.getDecisionReason() : null);
    }
}
