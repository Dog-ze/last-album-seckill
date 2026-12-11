package com.album.last.order.service;

import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.LocalDateTime;
import java.util.List;

/** The caller must let begin commit before invoking a completion service. */
@lombok.extern.slf4j.Slf4j
@Service
@RequiredArgsConstructor
public class RequestCompensationService {
    private final SeckillRequestRepository requests;
    private final ActivityRepository activities;
    private final OrderRepository orders;
    private final OrderFollowupTaskRepository tasks;
    private final SeckillRedisService redis;

    public record Decision(SeckillMessage message, SeckillCompensationType type) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 10)
    public Decision begin(String requestId, SeckillMessage expected, String reason,
                          LocalDateTime cutoff, boolean resumeOnly) {
        var request = requests.findByRequestIdForUpdate(requestId)
                .orElseThrow(() -> new IllegalStateException("Seckill request missing: " + requestId));
        if (expected != null) request.validateMessage(expected);
        if (request.isTerminal()) { log.debug("Compensation skipped: requestId={}, orderId={}, status={}", requestId, request.getOrderId(), request.getStatus()); return null; }
        if (request.recoveryPaused()) return null;
        request.requireNoOrder();
        if (request.getStatus() == SeckillRequestStatus.COMPENSATING)
            return new Decision(request.toMessage(), request.requireCompensationType());
        if (request.getStatus() != SeckillRequestStatus.PROCESSING)
            throw new IllegalStateException("Invalid request state");
        if (resumeOnly || (cutoff != null && !request.getUpdatedAt().isBefore(cutoff))) return null;
        requireAvailableActivity(request.getActivityId());
        var type = hasProtectedQualification(request) ? SeckillCompensationType.DUPLICATE : SeckillCompensationType.NORMAL;
        request.setCompensationType(type);
        request.setFailureReason(reason == null ? "Request cancelled" : reason.substring(0, Math.min(200, reason.length())));
        request.setStatus(SeckillRequestStatus.COMPENSATING);
        requests.saveAndFlush(request);
        OrderAudit.committed(log, "COMPENSATION_STARTED", requestId, request.getOrderId(), request.getActivityId(), request.getUserId(), type.name());
        return new Decision(request.toMessage(), type);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 10)
    public void complete(SeckillMessage message) {
        var request = requests.findByRequestIdForUpdate(message.requestId())
                .orElseThrow(() -> new IllegalStateException("Seckill request missing"));
        request.validateMessage(message);
        if (request.isTerminal() || request.recoveryPaused()) return;
        request.requireNoOrder();
        if (request.requireCompensationType() != SeckillCompensationType.NORMAL)
            throw new IllegalStateException("Not a normal compensation");
        requireAvailableActivity(request.getActivityId());
        if (request.usesTrackedReservation()) {
            redis.rollbackTrackedRequest(message.requestId(), message.activityId(), message.userId(),
                    false, hasProtectedQualification(request), request.hasConfirmedReservation());
        } else if (!redis.isRequestRollbackDone(message.requestId(), message.activityId(), message.userId(), false)) {
            if (hasProtectedQualification(request))
                throw new ReconciliationRequiredException("Qualification belongs to another order/task; reconciliation required");
            redis.rollbackRequest(message.requestId(), message.activityId(), message.userId());
        }
        OrderAudit.committed(log, "COMPENSATION_FINISHED", message.requestId(), request.getOrderId(), message.activityId(), message.userId(), "NORMAL");
        request.setReviewRequired(false);
        request.setStatus(SeckillRequestStatus.FAILED);
        requests.saveAndFlush(request);
    }

    /** Only for a confirmed insert rollback, never for an unknown commit outcome. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 10)
    public void rollbackUnsaved(SeckillMessage message) {
        if (requests.findByRequestIdForUpdate(message.requestId()).isPresent())
            throw new IllegalStateException("Request exists; use persisted compensation");
        requireAvailableActivity(message.activityId());
        if (orders.existsByActivityIdAndUserIdAndStatusIn(message.activityId(), message.userId(),
                List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID))
                || tasks.existsPendingQualification(message.activityId(), message.userId())
                || requests.existsByActivityIdAndUserIdAndStatusIn(message.activityId(), message.userId(),
                List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING)))
            throw new IllegalStateException("Reservation ownership uncertain; reconciliation required");
        redis.rollbackRequest(message.requestId(), message.activityId(), message.userId());
    }

    private boolean hasProtectedQualification(SeckillRequestEntity request) {
        return orders.existsByActivityIdAndUserIdAndStatusIn(request.getActivityId(), request.getUserId(),
                List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID))
                || tasks.existsPendingQualification(request.getActivityId(), request.getUserId());
    }

    private void requireAvailableActivity(Long activityId) {
        var activity = activities.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalStateException("Activity missing"));
        // Maintenance blocks new purchases; recovery remains serialized by the activity lock.
    }
}
