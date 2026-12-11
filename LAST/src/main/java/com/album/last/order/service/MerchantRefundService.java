package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.common.PageLimits;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.MerchantRefundResponse;
import com.album.last.order.refund.RefundActorType;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestEventEntity;
import com.album.last.order.refund.RefundRequestEventEntity.EventType;
import com.album.last.order.refund.RefundRequestEventRepository;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.user.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MerchantRefundService {

    public enum Decision {
        APPROVE,
        REJECT
    }

    public record RefundPage(List<MerchantRefundResponse> items, long total, int totalPages) {}

    private final MerchantRepository merchantRepository;
    private final OrderRepository orderRepository;
    private final RefundRequestRepository refundRequestRepository;
    private final RefundRequestEventRepository eventRepository;
    private final OrderRefundService orderRefundService;
    private final NotificationService notificationService;

    @Value("${app.refund.appeal-window-hours:168}")
    private int appealWindowHours;

    @Transactional(readOnly = true)
    public boolean hasPendingReminders(LoginUser loginUser) {
        return refundRequestRepository.countPendingReminders(requireMerchantId(loginUser)) > 0;
    }

    /**
     * 查询当前商户的退款请求列表。
     */
    @Transactional(readOnly = true)
    public RefundPage list(LoginUser loginUser, int page, int size, RefundRequestStatus status) {
        Long merchantId = requireMerchantId(loginUser);
        var pageable = PageLimits.of(page, size).withSort(Sort.unsorted());
        var result = refundRequestRepository.findMerchantRequests(merchantId, status, pageable);
        return new RefundPage(result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    /**
     * 商户审核退款请求。
     *
     * 通过后会执行退款操作、写入事件、发送通知。
     */
    @Transactional
    public MerchantRefundResponse decide(LoginUser loginUser, Long requestId, Decision decision, String reason) {
        Long merchantId = requireMerchantId(loginUser);
        if (decision == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结果");
        }

        // 先查订单 ID，再按订单、申请、活动的顺序加锁。
        Long orderId = refundRequestRepository.findOrderIdForMerchantRequest(requestId, merchantId)
                .orElseThrow(MerchantRefundService::requestNotFound);
        OrderEntity order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(MerchantRefundService::requestNotFound);
        RefundRequestEntity request = refundRequestRepository.findByIdForUpdate(requestId)
                .orElseThrow(MerchantRefundService::requestNotFound);

        if (!merchantId.equals(order.getMerchantId()) || !merchantId.equals(request.getMerchantId())
                || !orderId.equals(request.getOrderId()) || !order.getUserId().equals(request.getFanId())) {
            throw requestNotFound();
        }

        boolean approve = decision == Decision.APPROVE;
        RefundRequestStatus resultStatus = approve
                ? RefundRequestStatus.REFUNDED
                : RefundRequestStatus.MERCHANT_REJECTED;
        if (request.getStatus() == resultStatus && request.getDecidedByType() == RefundActorType.MERCHANT) {
            return MerchantRefundResponse.from(request, order);
        }
        if (request.getStatus() != RefundRequestStatus.PENDING_MERCHANT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这笔退款申请已经处理，请刷新后查看结果");
        }
        if (order.getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前订单状态无法审核退款");
        }


        String normalizedReason = reason == null ? "" : reason.strip();
        if (normalizedReason.length() > 500 || (!approve && normalizedReason.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "拒绝时须填写理由，最多 500 个字符");
        }

        LocalDateTime decidedAt = approve
                ? orderRefundService.executeApprovedRefund(order, request.getReason())
                : LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        request.setStatus(resultStatus);
        request.setDecidedByType(RefundActorType.MERCHANT);
        request.setDecidedByUserId(loginUser.getId());
        request.setDecidedAt(decidedAt);
        request.setDecisionReason(normalizedReason.isEmpty() ? null : normalizedReason);
        request.setReviewUntil(approve ? null : decidedAt.plusHours(appealWindowHours));

        recordEvent(request, loginUser.getId(),
                approve ? EventType.MERCHANT_APPROVED : EventType.MERCHANT_REJECTED,
                request.getDecisionReason(), decidedAt);
        if (approve) {
            recordEvent(request, loginUser.getId(), EventType.REFUNDED, null, decidedAt);
        }

        notificationService.createRefundReviewResult(order, approve);
        return MerchantRefundResponse.from(request, order);
    }

    /**
     * 检查当前登录用户是否为商户，并返回商户 ID。
     *
     * 如果不是商户或商户账号不可用，则抛出异常。
     */
    private Long requireMerchantId(LoginUser user) {
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        if (user.getRole() != UserRole.MERCHANT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有商家可以审核退款");
        }
        return merchantRepository.findByUserId(user.getId())
                .filter(merchant -> merchant.getStatus() == MerchantStatus.ACTIVE)
                .map(MerchantEntity::getId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "商家账号当前不可处理退款"));
    }

    private static ResponseStatusException requestNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "退款申请不存在");
    }

    /**
     * 记录退款申请事件。
     *
     * @param request 退款申请
     * @param userId 操作用户 ID
     * @param type 事件类型
     * @param note 备注
     * @param now 当前时间
     */
    private void recordEvent(RefundRequestEntity request, Long userId, EventType type, String note, LocalDateTime now) {
        RefundRequestEventEntity event = new RefundRequestEventEntity();
        event.setRefundRequestId(request.getId());
        event.setEventType(type);
        event.setEventKey(type.name());
        event.setActorType(RefundActorType.MERCHANT);
        event.setActorUserId(userId);
        event.setNote(note);
        event.setCreatedAt(now);
        eventRepository.save(event);
    }
}
