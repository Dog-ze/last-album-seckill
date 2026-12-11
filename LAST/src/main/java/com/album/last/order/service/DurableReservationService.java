package com.album.last.order.service;

import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** The request row fences delayed reservation calls, even after Redis expiry. */
@Service @RequiredArgsConstructor
public class DurableReservationService {
    private final SeckillRequestRepository requests;
    private final SeckillRedisService redis;
    private final com.album.last.activity.ActivityRepository activities;
    public boolean isDefinitelySoldOut(Long activityId, Long userId) {
        return redis.isDefinitelySoldOut(activityId, userId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = 10)
    public SeckillRedisResult trySeckill(String id, Long activityId, Long userId) {
        var request = requests.findByRequestIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "购买请求不存在"));
        request.validateMessage(new SeckillMessage(id, activityId, userId));
        if (request.getStatus() != SeckillRequestStatus.PROCESSING || request.recoveryPaused()
                || !request.usesTrackedReservation() || request.hasConfirmedReservation())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "旧请求已停止，请重新发起购买");
        final com.album.last.activity.ActivityEntity activity;
        try {
            activity = activities.findByIdForReservation(activityId)
                    .orElseThrow(() -> new ReservationNotAttemptedException("活动不存在，请刷新后重试"));
        } catch (org.springframework.dao.PessimisticLockingFailureException busy) {
            throw new ReservationNotAttemptedException(HttpStatus.CONFLICT, "活动状态正在更新，请稍后重试", busy);
        } catch (org.springframework.dao.DataAccessException unavailable) {
            throw new ReservationNotAttemptedException(HttpStatus.SERVICE_UNAVAILABLE, "活动服务暂时不可用，请稍后重试", unavailable);
        }
        if (activity.isMaintenanceEnabled())
            throw new ReservationNotAttemptedException("活动维护中，请稍后重新购买");
        // Eligibility may have been checked before waiting for this lock.
        var now = java.time.LocalDateTime.now();
        if (activity.getStatus() != com.album.last.activity.ActivityStatus.PUBLISHED
                || activity.getSaleStartTime() == null || activity.getSaleEndTime() == null
                || now.isBefore(activity.getSaleStartTime()) || !now.isBefore(activity.getSaleEndTime()))
            throw new ReservationNotAttemptedException("活动当前不在销售时间内，请刷新后重试");
        return redis.trySeckill(id, activityId, userId);
    }
}
