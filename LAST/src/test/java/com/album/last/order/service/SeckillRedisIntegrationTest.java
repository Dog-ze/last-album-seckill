package com.album.last.order.service;

import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.followup.OrderFollowupRedis;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.seckill.SeckillRedisResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="last.test.redisIntegration", matches="true")
@SpringBootTest(properties = "app.order-followup.enabled=false")
class SeckillRedisIntegrationTest {

    private static final Long ACTIVITY_ID = 9_999_991L;

    @Autowired
    private ActivityStockService activityStockService;

    @Autowired
    private SeckillRedisService seckillRedisService;

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @Autowired
    private OrderFollowupRedis followupRedis;

    private final java.util.List<String> reservationIds = new java.util.ArrayList<>();
    private SeckillRedisResult reserve(Long activityId, Long userId) {
        String id = java.util.UUID.randomUUID().toString().replace("-", "");
        reservationIds.add(id);
        return seckillRedisService.trySeckill(id, activityId, userId);
    }

    @AfterEach
    void clearTestRedisData() {
        for (String id : reservationIds) stringRedisTemplate.delete("seckill:reservation:" + id);
        stringRedisTemplate.delete("seckill:followup:done:9999991003");
        stringRedisTemplate.delete("seckill:followup:done:9999991001");
        stringRedisTemplate.delete("seckill:followup:done:9999991002");
        stringRedisTemplate.delete("seckill:followup:done:9999991004");
        stringRedisTemplate.delete(activityStockService.getStockKey(ACTIVITY_ID));
        stringRedisTemplate.delete(
                activityStockService.getPurchasedUsersKey(ACTIVITY_ID)
        );
    }

    @Test
    void sameUserCannotDeductStockTwice() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);

        SeckillRedisResult firstResult = reserve(
                ACTIVITY_ID,
                1001L
        );
        SeckillRedisResult secondResult = reserve(
                ACTIVITY_ID,
                1001L
        );

        assertEquals(SeckillRedisResult.SUCCESS, firstResult);
        assertEquals(SeckillRedisResult.DUPLICATE, secondResult);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
    }

    @Test
    void onlyOneUserCanClaimTheLastStockItem() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);

        SeckillRedisResult firstResult = reserve(
                ACTIVITY_ID,
                1001L
        );
        SeckillRedisResult secondResult = reserve(
                ACTIVITY_ID,
                1002L
        );

        assertEquals(SeckillRedisResult.SUCCESS, firstResult);
        assertEquals(SeckillRedisResult.SOLD_OUT, secondResult);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
    }

    @Test
    void waitlistTransferKeepsStockAtZeroAndChangesQualifiedUser() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        reserve(ACTIVITY_ID, 1001L);

        followupRedis.execute(task(9999991003L, 1001L, 1002L));

        String purchasedUsersKey = activityStockService
                .getPurchasedUsersKey(ACTIVITY_ID);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertFalse(stringRedisTemplate.opsForSet().isMember(
                purchasedUsersKey,
                "1001"
        ));
        assertTrue(stringRedisTemplate.opsForSet().isMember(
                purchasedUsersKey,
                "1002"
        ));
    }

    @Test
    void retryingReleaseDoesNotReleaseAUsersNewPurchase() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        assertEquals(SeckillRedisResult.SUCCESS, reserve(ACTIVITY_ID, 1001L));
        OrderFollowupTask task = task(9999991001L, 1001L, null);
        followupRedis.execute(task);
        followupRedis.execute(task);
        assertEquals(1, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertEquals(SeckillRedisResult.SUCCESS, reserve(ACTIVITY_ID, 1001L));
        followupRedis.execute(task);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertTrue(stringRedisTemplate.opsForSet().isMember(
                activityStockService.getPurchasedUsersKey(ACTIVITY_ID), "1001"));
    }

    @Test
    void transferCanBeRetriedAfterNextUserHasReleasedAndOriginalUserBuysAgain() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        assertEquals(SeckillRedisResult.SUCCESS, reserve(ACTIVITY_ID, 1001L));
        OrderFollowupTask first = task(9999991001L, 1001L, 1002L);
        OrderFollowupTask second = task(9999991002L, 1002L, null);
        followupRedis.execute(first);
        followupRedis.execute(first);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
        followupRedis.execute(second);
        assertEquals(1, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertEquals(SeckillRedisResult.SUCCESS, reserve(ACTIVITY_ID, 1001L));
        followupRedis.execute(first);
        followupRedis.execute(second);
        assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertTrue(stringRedisTemplate.opsForSet().isMember(
                activityStockService.getPurchasedUsersKey(ACTIVITY_ID), "1001"));
        assertFalse(stringRedisTemplate.opsForSet().isMember(
                activityStockService.getPurchasedUsersKey(ACTIVITY_ID), "1002"));
    }

    @Test
    void missingSourceWithoutMarkerRequiresReconciliationWithoutMutation() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        OrderFollowupTask task = task(9999991004L, 1001L, null);
        org.junit.jupiter.api.Assertions.assertThrows(ReconciliationRequiredException.class,
                () -> followupRedis.execute(task));
        assertEquals(1, activityStockService.getAvailableStock(ACTIVITY_ID));
        assertEquals(Boolean.FALSE, stringRedisTemplate.hasKey("seckill:followup:done:9999991004"));
    }

    @Test
    void missingHandoffSourceDoesNotPretendTheTargetQualificationWasCreated() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        OrderFollowupTask task = task(9999991004L, 1001L, 1002L);
        org.junit.jupiter.api.Assertions.assertThrows(ReconciliationRequiredException.class,
                () -> followupRedis.execute(task));
        assertFalse(Boolean.TRUE.equals(stringRedisTemplate.opsForSet().isMember(
                activityStockService.getPurchasedUsersKey(ACTIVITY_ID), "1002")));
        assertEquals(Boolean.FALSE, stringRedisTemplate.hasKey("seckill:followup:done:9999991004"));
    }

    @Test
    void anExistingCompletionMarkerStillMakesRetriesIdempotent() {
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        stringRedisTemplate.opsForValue().set("seckill:followup:done:9999991004", "1");
        followupRedis.execute(task(9999991004L, 1001L, null));
        assertEquals(1, activityStockService.getAvailableStock(ACTIVITY_ID));
    }

    private OrderFollowupTask task(Long sourceOrderId, Long fromUserId, Long toUserId) {        OrderFollowupTask task = new OrderFollowupTask();
        task.setSourceOrderId(sourceOrderId);
        task.setActivityId(ACTIVITY_ID);
        task.setFromUserId(fromUserId);
        task.setToUserId(toUserId);
        return task;
    }
}
