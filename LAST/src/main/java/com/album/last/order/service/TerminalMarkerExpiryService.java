package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.order.seckill.*;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.LocalDateTime;
import java.util.List;

/** Expire markers only after durable terminal evidence exists. Retain DB rows. */
@Service @RequiredArgsConstructor
public class TerminalMarkerExpiryService {
    private final SeckillRedisKeys redisKeys;
    private final SeckillRequestRepository requests;
    private final OrderFollowupTaskRepository tasks;
    private final StringRedisTemplate redis;
    private final org.springframework.data.redis.core.script.DefaultRedisScript<Long> expireOnce = new org.springframework.data.redis.core.script.DefaultRedisScript<>("""
        local changed = 0
        for i = 1, #KEYS do
            if redis.call('TTL', KEYS[i]) == -1 then
                redis.call('EXPIRE', KEYS[i], ARGV[1])
                changed = changed + 1
            end
        end
        return changed
        """, Long.class);
    @Transactional
    public void request(String id) {
        var r = requests.findByRequestIdForUpdate(id).orElse(null);
        if (r == null || r.getMarkerExpiryProcessedAt() != null || !r.isTerminal() || !r.usesTrackedReservation()) return;
        expireMarkers(List.of(redisKeys.reservation(r.getActivityId(), id),
                redisKeys.rollback(r.getActivityId(), id, false),
                redisKeys.rollback(r.getActivityId(), id, true)));
        r.setMarkerExpiryProcessedAt(LocalDateTime.now());
    }
    @Transactional
    public void task(Long id) {
        var t = tasks.findByIdForUpdate(id).orElse(null);
        if (t == null || t.getMarkerExpiryProcessedAt() != null || !t.isCompleted() || !t.isRedisDone() || !t.isMessageDone()) return;
        expireMarkers(List.of(redisKeys.followup(t.getActivityId(), t.getSourceOrderId())));
        t.setMarkerExpiryProcessedAt(LocalDateTime.now());
    }

    private void expireMarkers(List<String> keys) {
        if (redis.execute(expireOnce, keys, "604800") == null) {
            throw new IllegalStateException("Missing Redis marker expiry result");
        }
    }
}
