package com.album.last.order.service;

import com.album.last.order.seckill.*;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Duration;

/** Expire markers only after durable terminal evidence exists. Retain DB rows. */
@Service @RequiredArgsConstructor
public class TerminalMarkerExpiryService {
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
        if (r == null || !r.isTerminal() || !r.usesTrackedReservation()) return;
        redis.execute(expireOnce, java.util.List.of("seckill:reservation:" + id, "seckill:request-rollback:" + id, "seckill:duplicate-rollback:" + id), "604800");
    }
    @Transactional
    public void task(Long id) {
        var t = tasks.findByIdForUpdate(id).orElse(null);
        if (t == null || !t.isCompleted() || !t.isRedisDone() || !t.isMessageDone()) return;
        redis.execute(expireOnce, java.util.List.of("seckill:followup:done:" + t.getSourceOrderId()), "604800");
    }
}
