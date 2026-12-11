package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.notification.service.NotificationService;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundActorType;
import com.album.last.order.refund.RefundRequestEntity;
import com.album.last.order.refund.RefundRequestEventEntity;
import com.album.last.order.refund.RefundRequestEventEntity.EventType;
import com.album.last.order.refund.RefundRequestEventRepository;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.user.UserRole;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AdminRefundReviewService {
    private final OrderRepository orders;
    private final RefundRequestRepository requests;
    private final OrderRefundService refunds;
    private final RefundRequestEventRepository events;
    private final NotificationService notifications;

    @Transactional
    public void approve(LoginUser admin, Long requestId) {
        requireAdmin(admin);
        var review = lockReview(requestId);
        var order = review.order();
        var request = review.request();

        if (request.getStatus() == RefundRequestStatus.REFUNDED
                && request.getDecidedByType() == RefundActorType.ADMIN
                && order.getStatus() == OrderStatus.REFUNDED) {
            return;
        }

        requirePendingReview(review);

        LocalDateTime approvedAt = refunds.executeApprovedRefund(order, request.getReason());
        saveDecision(request, admin.getId(), RefundRequestStatus.REFUNDED, null, approvedAt);

        recordEvent(requestId, admin.getId(), EventType.PLATFORM_APPROVED, null, approvedAt);
        recordEvent(requestId, admin.getId(), EventType.REFUNDED, null, approvedAt);
        notifications.createRefundReviewResult(order, true);
    }

    @Transactional
    public void reject(LoginUser admin, Long requestId, String reason) {
        requireAdmin(admin);

        String normalizedReason = reason == null ? "" : reason.strip();
        if (normalizedReason.isEmpty() || normalizedReason.length() > 500) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "请填写拒绝理由，最多 500 个字符"
            );
        }

        var review = lockReview(requestId);
        var request = review.request();
        if (request.getStatus() == RefundRequestStatus.PLATFORM_REJECTED
                && request.getDecidedByType() == RefundActorType.ADMIN
                && Objects.equals(request.getDecidedByUserId(), admin.getId())
                && normalizedReason.equals(request.getDecisionReason())) {
            return;
        }

        requirePendingReview(review);

        LocalDateTime rejectedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        saveDecision(request, admin.getId(), RefundRequestStatus.PLATFORM_REJECTED, normalizedReason, rejectedAt);
        recordEvent(requestId, admin.getId(), EventType.PLATFORM_REJECTED, normalizedReason, rejectedAt);
        notifications.createPlatformRefundRejection(review.order(), normalizedReason);
    }

    private static void requireAdmin(LoginUser admin) {
        if (admin == null || admin.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有管理员可以审核平台退款");
        }
    }

    private LockedReview lockReview(Long requestId) {
        // 与商家审批和平台转交保持一致，先锁订单，再锁申请。
        Long orderId = requests.findOrderIdForRequest(requestId)
                .orElseThrow(AdminRefundReviewService::notFound);
        OrderEntity order = orders.findByIdForUpdate(orderId)
                .orElseThrow(AdminRefundReviewService::notFound);
        RefundRequestEntity request = requests.findByIdForUpdate(requestId)
                .orElseThrow(AdminRefundReviewService::notFound);
        if (!orderId.equals(request.getOrderId())
                || !order.getUserId().equals(request.getFanId())
                || !order.getMerchantId().equals(request.getMerchantId())) {
            throw notFound();
        }

        return new LockedReview(order, request);
    }

    private static void requirePendingReview(LockedReview review) {
        if (review.request().getStatus() != RefundRequestStatus.PLATFORM_REVIEW) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "该申请已处理或不在平台待审核队列，请刷新列表"
            );
        }
        if (review.order().getStatus() != OrderStatus.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "当前订单状态无法审核退款");
        }
    }

    private static void saveDecision(
            RefundRequestEntity request,
            Long adminId,
            RefundRequestStatus status,
            String reason,
            LocalDateTime decidedAt
    ) {
        request.setStatus(status);
        request.setDecidedByType(RefundActorType.ADMIN);
        request.setDecidedByUserId(adminId);
        request.setDecidedAt(decidedAt);
        request.setDecisionReason(reason);
        request.setReviewUntil(null);
    }

    private void recordEvent(
            Long requestId, Long adminId, EventType type, String note, LocalDateTime time
    ) {
        var event = new RefundRequestEventEntity();
        event.setRefundRequestId(requestId);
        event.setEventType(type);
        event.setEventKey(type.name());
        event.setActorType(RefundActorType.ADMIN);
        event.setActorUserId(adminId);
        event.setNote(note);
        event.setCreatedAt(time);
        events.save(event);
    }

    private record LockedReview(OrderEntity order, RefundRequestEntity request) {}

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "退款申请不存在");
    }
}
