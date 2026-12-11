package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;
import com.album.last.activity.*;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.*;
import com.album.last.order.seckill.*;
import jakarta.persistence.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class ReviewedRequestClosureServiceTest {
    final SeckillRequestRepository requests=mock(SeckillRequestRepository.class);
    final ActivityRepository activities=mock(ActivityRepository.class);
    final EntityManager em=mock(EntityManager.class);
    final StringRedisTemplate redis=mock(StringRedisTemplate.class);
    final ActivityStockService stock=mock(ActivityStockService.class);
    final ReviewedRequestClosureService service=new ReviewedRequestClosureService(new SeckillRedisKeys(false), requests,activities,em,redis,stock);
    final ActivityEntity activity=new ActivityEntity();
    TypedQuery<SeckillRequestEntity> batchQuery;
    TypedQuery<Long> count;
    SeckillRequestEntity first, second;
    @SuppressWarnings("unchecked")
    void prepare(long redisResult) {
        first=row("r1",2L);second=row("r2",3L);
        batchQuery=mock(TypedQuery.class,RETURNS_SELF);
        when(em.createQuery(anyString(),eq(SeckillRequestEntity.class))).thenReturn(batchQuery);
        when(batchQuery.getResultList()).thenReturn(List.of(first,second));
        activity.setId(1L);activity.setTotalStock(20);activity.setMaintenanceEnabled(true);
        when(activities.findByIdForUpdate(1L)).thenReturn(Optional.of(activity));
        count=mock(TypedQuery.class,RETURNS_SELF);
        when(em.createQuery(anyString(),eq(Long.class))).thenReturn(count);when(count.getSingleResult()).thenReturn(2L,0L);
        TypedQuery<OrderEntity> orders=mock(TypedQuery.class,RETURNS_SELF);
        when(em.createQuery(anyString(),eq(OrderEntity.class))).thenReturn(orders);when(orders.getResultList()).thenReturn(List.of());
        when(stock.getStockKey(1L)).thenReturn("stock");when(stock.getPurchasedUsersKey(1L)).thenReturn("users");
        doReturn(redisResult).when(redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),anyList(),any(Object[].class));
    }
    SeckillRequestEntity row(String id,Long user) {
        var r=new SeckillRequestEntity();r.setRequestId(id);r.setActivityId(1L);r.setUserId(user);
        r.setStatus(SeckillRequestStatus.COMPENSATING);r.setReviewRequired(true);return r;
    }
    @Test void allPausedRequestsCloseTogetherWithoutRefundingInventory() {
        prepare(1);assertEquals(2,service.closeActivity(1L,9L,"inventory checked"));
        for(var r:List.of(first,second)){assertEquals(SeckillRequestStatus.FAILED,r.getStatus());assertFalse(r.getReviewRequired());}
        verify(redis).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
            eq(List.of("stock","users","seckill:reservation:r1","seckill:reservation:r2")),
            eq("20"),eq("0"),eq("CANCELLED:1:2"),eq("CANCELLED:1:3"));
        verify(batchQuery).setLockMode(LockModeType.PESSIMISTIC_WRITE);
    }
    @Test void mismatchCannotPartiallyCompleteBatch() {
        prepare(-2);assertThrows(ResponseStatusException.class,()->service.closeActivity(1L,9L,"checked"));
        assertEquals(SeckillRequestStatus.COMPENSATING,first.getStatus());assertEquals(SeckillRequestStatus.COMPENSATING,second.getStatus());
    }
    @Test void runningRequestPreventsClosingWholeBatch() {
        prepare(1);second.setReviewRequired(false);
        assertThrows(ResponseStatusException.class,()->service.closeActivity(1L,9L,"checked"));verifyNoInteractions(redis);
    }
    @Test void requestsAppearingDuringLockWaitRequireAnotherReview() {
        prepare(1);when(count.getSingleResult()).thenReturn(3L);
        assertThrows(ResponseStatusException.class,()->service.closeActivity(1L,9L,"checked"));verifyNoInteractions(redis);
    }
    @Test void missingMaintenanceCannotTouchRedis() {
        prepare(1);activity.setMaintenanceEnabled(false);
        assertThrows(ResponseStatusException.class,()->service.closeActivity(1L,9L,"checked"));verifyNoInteractions(redis);
    }
    @Test void repeatedCompletedBatchIsNoOp() {
        prepare(1);when(batchQuery.getResultList()).thenReturn(List.of(first,second),List.of());
        service.closeActivity(1L,9L,"checked");clearInvocations(redis);
        assertEquals(0,service.closeActivity(1L,9L,"repeat"));verifyNoInteractions(redis);
    }
    @Test void linkedOrderCannotBeHiddenByClosure() {
        prepare(1);second.setOrderId(77L);
        assertThrows(IllegalStateException.class,()->service.closeActivity(1L,9L,"checked"));verifyNoInteractions(redis);
    }
}
