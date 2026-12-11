package com.album.last.waitlist.controller;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.*;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.*;
import com.album.last.order.followup.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminFollowupInspectionControllerTest {
    @org.mockito.Spy SeckillRedisKeys redisKeys = new SeckillRedisKeys(false);
    @Mock OrderFollowupTaskRepository tasks;
    @Mock ActivityRepository activities;
    @Mock OrderRepository orders;
    @Mock ActivityStockService stock;
    @Mock StringRedisTemplate redis;
    @Mock ValueOperations<String, String> values;
    @Mock SetOperations<String, String> sets;
    @Mock EntityManager em;
    @Mock TypedQuery<OrderFollowupTask> taskQuery;
    @Mock TypedQuery<OrderEntity> orderQuery;
    @Mock TypedQuery<Long> countQuery;
    @InjectMocks AdminFollowupInspectionController controller;

    @Test void reportsTaskChainAndMissingQualificationWithoutWriting() {
        OrderFollowupTask task = new OrderFollowupTask();
        task.setId(53L); task.setActivityId(3L); task.setSourceOrderId(65L); task.setTargetOrderId(67L); task.setFromUserId(13L); task.setToUserId(15L);
        ActivityEntity activity = new ActivityEntity(); activity.setId(3L); activity.setName("活动"); activity.setStatus(ActivityStatus.PUBLISHED); activity.setTotalStock(1); activity.setAvailableStock(1);
        OrderEntity source = new OrderEntity(); source.setId(65L); source.setStatus(OrderStatus.CLOSED); source.setSource(OrderSource.WAITLIST);
        OrderEntity target = new OrderEntity(); target.setId(67L); target.setStatus(OrderStatus.CLOSED); target.setSource(OrderSource.WAITLIST);
        OrderFollowupTask previous = new OrderFollowupTask(); previous.setId(52L);
        OrderFollowupTask next = new OrderFollowupTask(); next.setId(54L);
        when(tasks.findById(53L)).thenReturn(Optional.of(task)); when(activities.findById(3L)).thenReturn(Optional.of(activity));
        when(orders.findById(65L)).thenReturn(Optional.of(source)); when(orders.findById(67L)).thenReturn(Optional.of(target));
        when(em.createQuery(anyString(), eq(OrderFollowupTask.class))).thenReturn(taskQuery);
        when(taskQuery.setParameter(anyString(), any())).thenReturn(taskQuery);
        when(taskQuery.getResultList()).thenReturn(List.of(previous), List.of(next));
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(countQuery);
        when(countQuery.setParameter(anyString(), any())).thenReturn(countQuery); when(countQuery.getSingleResult()).thenReturn(1L);
        when(em.createQuery(anyString(), eq(OrderEntity.class))).thenReturn(orderQuery);
        when(orderQuery.setParameter(anyString(), any())).thenReturn(orderQuery); when(orderQuery.setMaxResults(anyInt())).thenReturn(orderQuery); when(orderQuery.getResultList()).thenReturn(List.of(source));
        when(stock.getStockKey(3L)).thenReturn("stock:3"); when(stock.getPurchasedUsersKey(3L)).thenReturn("users:3");
        when(redis.opsForValue()).thenReturn(values); when(values.get("stock:3")).thenReturn("0"); when(redis.opsForSet()).thenReturn(sets);
        when(sets.isMember("users:3", "13")).thenReturn(false); when(sets.isMember("users:3", "15")).thenReturn(false); when(redis.hasKey("seckill:followup:done:65")).thenReturn(false);
        var result = controller.inspect(53L).getData();
        assertEquals("0", result.redis().redisStockValue()); assertFalse(result.redis().sourceUserHasQualification());
        assertEquals(52L, result.previousTasks().get(0).id()); assertEquals(54L, result.nextTasks().get(0).id());
        assertEquals(1L, result.activeOrderCount()); assertEquals("CLOSED", result.sourceOrder().status());
        verify(redis, never()).delete(anyString()); verify(tasks, never()).save(any());
    }
    @Test void unknownTaskReturnsNotFound() {
        when(tasks.findById(53L)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> controller.inspect(53L)).getStatusCode().value());
    }
    @Test void invalidTaskIdReturnsBadRequest() {
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.inspect(0L)).getStatusCode().value());
        verifyNoInteractions(tasks, redis);
    }
}
