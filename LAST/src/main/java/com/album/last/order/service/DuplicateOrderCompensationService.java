package com.album.last.order.service;

import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillCompensationType;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.order.seckill.message.SeckillMessage;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@lombok.extern.slf4j.Slf4j
@Service
@AllArgsConstructor
public class DuplicateOrderCompensationService {
    private final SeckillRequestRepository requests;
    private final ActivityRepository activities;
    private final OrderRepository orders;
    private final OrderFollowupTaskRepository followupTasks;
    private final SeckillRedisService redis;

    /** 先提交拒绝结果。只有提交成功，调用方才允许归还库存。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 10)
    public boolean reject(SeckillMessage message) {
        SeckillRequestEntity request = requests.findByRequestIdForUpdate(message.requestId()).orElse(null);
        if (request == null) throw new IllegalStateException("Seckill request missing");
        request.validateMessage(message);
        if (request.isTerminal()) return false;
        if (request.recoveryPaused()) return false;
        request.requireNoOrder();
        if (isDuplicateRejection(request)) return true;
        if (request.getStatus() != SeckillRequestStatus.PROCESSING) return false;
        request.setStatus(SeckillRequestStatus.COMPENSATING);
        request.setCompensationType(SeckillCompensationType.DUPLICATE);
        request.setFailureReason(DuplicateActiveOrderException.FAILURE_REASON);
        requests.saveAndFlush(request);
        return true;
    }

    /** 拒绝决定已持久化；即使补偿后本事务失败，重投也不会重新建单。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 10)
    public void compensate(SeckillMessage message) {
        SeckillRequestEntity request = requests.findByRequestIdForUpdate(message.requestId()).orElse(null);
        if (request == null) throw new IllegalStateException("Seckill request missing");
        request.validateMessage(message);
        if (request.isTerminal() || request.recoveryPaused()) return;
        if (request.getStatus() == SeckillRequestStatus.PROCESSING) return;
        request.requireNoOrder();
        if (!isDuplicateRejection(request)) throw new IllegalStateException("Not a duplicate compensation");
        var activity = activities.findByIdForUpdate(request.getActivityId())
                .orElseThrow(() -> new IllegalStateException("活动不存在"));
        // Recovery is allowed under maintenance, protected by the activity lock.
        if (request.usesTrackedReservation()
                || !redis.isRequestRollbackDone(request.getRequestId(), request.getActivityId(), request.getUserId(), true)) {
            boolean keepQualification = orders.existsByActivityIdAndUserIdAndStatusIn(
                    request.getActivityId(), request.getUserId(),
                    List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID))
                    || followupTasks.existsPendingQualification(request.getActivityId(), request.getUserId());
            if (request.usesTrackedReservation()) {
                redis.rollbackTrackedRequest(request.getRequestId(), request.getActivityId(),
                        request.getUserId(), true, keepQualification, request.hasConfirmedReservation());
            } else {
                redis.rollbackDuplicateRequest(request.getRequestId(), request.getActivityId(),
                        request.getUserId(), keepQualification);
            }
        }
        OrderAudit.committed(log, "COMPENSATION_FINISHED", message.requestId(), request.getOrderId(), message.activityId(), message.userId(), "DUPLICATE");
        request.setReviewRequired(false);
        request.setStatus(SeckillRequestStatus.FAILED);
        requests.saveAndFlush(request);
    }

    private boolean isDuplicateRejection(SeckillRequestEntity request) {
        return request.getStatus() == SeckillRequestStatus.COMPENSATING
                && request.requireCompensationType() == SeckillCompensationType.DUPLICATE;
    }

}
