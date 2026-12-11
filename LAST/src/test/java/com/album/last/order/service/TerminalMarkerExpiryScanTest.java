package com.album.last.order.service;

import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
class TerminalMarkerExpiryScanTest {
    @Autowired EntityManager em;
    @Autowired TerminalMarkerExpiryService expiry;
    @Autowired SeckillRequestRepository requests;
    @Autowired OrderFollowupTaskRepository tasks;
    @Autowired SeckillRedisKeys keys;
    @MockitoBean StringRedisTemplate redis;

    @Test
    void retriesFailedRedisCallAndSkipsCompletedRowsOnLaterScans() throws Exception {
        var request = new SeckillRequestEntity();
        request.setRequestId(UUID.randomUUID().toString());
        request.setActivityId(791L);
        request.setUserId(792L);
        request.setReservationTracked(true);
        request.setStatus(SeckillRequestStatus.SUCCESS);
        requests.saveAndFlush(request);
        var task = new OrderFollowupTask();
        task.setActivityId(791L);
        task.setFromUserId(792L);
        task.setSourceOrderId(793L);
        task.setCompleted(true);
        task.setRedisDone(true);
        task.setMessageDone(true);
        tasks.saveAndFlush(task);

        try (var server = TestRedisServer.start()) {
            var config = new RedisStandaloneConfiguration("127.0.0.1", server.port);
            config.setPassword(server.password);
            var factory = new LettuceConnectionFactory(config);
            try {
                factory.afterPropertiesSet();
                var live = new StringRedisTemplate(factory);
                var key = keys.reservation(791L, request.getRequestId());
                live.opsForValue().set(key, "1");
                var requestKeys = List.of(key, keys.rollback(791L, request.getRequestId(), false),
                        keys.rollback(791L, request.getRequestId(), true));
                doThrow(new IllegalStateException("Redis unavailable"))
                        .doAnswer(call -> live.execute(call.<RedisScript<Long>>getArgument(0), requestKeys, "604800"))
                        .when(redis).execute(any(RedisScript.class), eq(requestKeys), eq("604800"));
                var taskKeys = List.of(keys.followup(791L, 793L));
                doAnswer(call -> live.execute(call.<RedisScript<Long>>getArgument(0), taskKeys, "604800"))
                        .when(redis).execute(any(RedisScript.class), eq(taskKeys), eq("604800"));

                var scheduler = new TerminalMarkerExpiryScheduler(em, expiry);
                scheduler.expire();
                assertNull(requests.findById(request.getId()).orElseThrow().getMarkerExpiryProcessedAt());
                assertNotNull(tasks.findById(task.getId()).orElseThrow().getMarkerExpiryProcessedAt());
                assertEquals(-1L, live.getExpire(key));
                scheduler.expire();
                assertNotNull(requests.findById(request.getId()).orElseThrow().getMarkerExpiryProcessedAt());
                assertTrue(live.getExpire(key) > 604700);
                clearInvocations(redis);
                scheduler.expire();
                verifyNoInteractions(redis);
            } finally {
                factory.destroy();
            }
        } finally {
            tasks.deleteById(task.getId());
            requests.deleteById(request.getId());
        }
    }
}
