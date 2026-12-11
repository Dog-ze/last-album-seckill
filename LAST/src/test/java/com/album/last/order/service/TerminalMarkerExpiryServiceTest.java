package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;
import com.album.last.order.seckill.*;
import com.album.last.order.followup.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.Optional;
import static org.mockito.Mockito.*;
class TerminalMarkerExpiryServiceTest {
    @Test void unresolvedRequestNeverGetsTTL() {
        var rows=mock(SeckillRequestRepository.class);var tasks=mock(OrderFollowupTaskRepository.class);var redis=mock(StringRedisTemplate.class);
        var r=new SeckillRequestEntity();r.setStatus(SeckillRequestStatus.COMPENSATING);r.setReservationTracked(true);r.setReviewRequired(true);
        when(rows.findByRequestIdForUpdate("r")).thenReturn(Optional.of(r));
        new TerminalMarkerExpiryService(new SeckillRedisKeys(false), rows,tasks,redis).request("r");verifyNoInteractions(redis);
    }
    @Test void unfinishedTaskNeverGetsTTL() {
        var rows=mock(SeckillRequestRepository.class);var tasks=mock(OrderFollowupTaskRepository.class);var redis=mock(StringRedisTemplate.class);
        var t=new OrderFollowupTask();t.setRedisDone(true);t.setCompleted(false);
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(t));
        new TerminalMarkerExpiryService(new SeckillRedisKeys(false), rows,tasks,redis).task(1L);verifyNoInteractions(redis);
    }
}
