package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.followup.OrderFollowupRedis;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.seckill.SeckillRedisResult;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

@Import(TestRedisConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {
        "app.order-followup.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:seckill_redis;MODE=MySQL;DB_CLOSE_DELAY=-1"
})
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

    @Autowired
    private ActivityRepository activities;

    @Autowired
    private SeckillRequestRepository requests;

    @Autowired
    private SeckillService seckillService;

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
    void soldOutRequestUsesRealRedisAndCreatesNoDatabaseRequest() {
        var activity = new ActivityEntity();
        activity.setMerchantId(1L);
        activity.setAlbumId(1L);
        activity.setName("Sold out precheck");
        activity.setPrice(BigDecimal.ONE);
        activity.setTotalStock(1);
        activity.setAvailableStock(1);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(15);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(LocalDateTime.now().minusHours(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        Long activityId = activities.saveAndFlush(activity).getId();
        activityStockService.initializeStock(activityId, 0);
        try {
            var fan = new LoginUser(1002L, "fan1002", UserRole.FAN);
            var response = seckillService.seckill(fan, activityId);
            assertEquals(SeckillRedisResult.SOLD_OUT, response.getResult());
            assertNull(response.getRequestId());
            assertTrue(requests.findByActivityIdAndUserId(activityId, fan.getId()).isEmpty());
        } finally {
            stringRedisTemplate.delete(activityStockService.getStockKey(activityId));
            stringRedisTemplate.delete(activityStockService.getPurchasedUsersKey(activityId));
        }
    }

    @Test
    void precheckReturnsSoldOutOnlyForValidZeroStockWithoutExistingQualification() {
        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1001L));
        activityStockService.initializeStock(ACTIVITY_ID, 1);
        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1001L));

        assertEquals(SeckillRedisResult.SUCCESS, reserve(ACTIVITY_ID, 1001L));
        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1001L));
        assertTrue(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1002L));

        String purchasedUsersKey = activityStockService.getPurchasedUsersKey(ACTIVITY_ID);
        stringRedisTemplate.delete(purchasedUsersKey);
        stringRedisTemplate.opsForValue().set(purchasedUsersKey, "invalid user set");
        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1002L));

        stringRedisTemplate.delete(purchasedUsersKey);
        stringRedisTemplate.opsForValue().set(activityStockService.getStockKey(ACTIVITY_ID), "00");
        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, 1002L));
    }

    @Test
    void oneHundredConcurrentRequestsCanReserveOnlyFiftyUnits() throws Exception {
        activityStockService.initializeStock(ACTIVITY_ID, 50);
        var pool = Executors.newFixedThreadPool(20);
        var start = new CountDownLatch(1);
        try {
            var results = new ArrayList<Future<SeckillRedisResult>>();
            for (long userId = 1; userId <= 100; userId++) {
                long fanId = userId;
                String requestId = UUID.randomUUID().toString().replace("-", "");
                reservationIds.add(requestId);
                results.add(pool.submit(() -> {
                    start.await();
                    if (seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, fanId)) {
                        return SeckillRedisResult.SOLD_OUT;
                    }
                    return seckillRedisService.trySeckill(requestId, ACTIVITY_ID, fanId);
                }));
            }
            start.countDown();

            int successful = 0;
            for (var result : results) {
                var reservation = result.get(10, TimeUnit.SECONDS);
                if (reservation == SeckillRedisResult.SUCCESS) {
                    successful++;
                } else {
                    assertEquals(SeckillRedisResult.SOLD_OUT, reservation);
                }
            }
            assertEquals(50, successful);
            assertEquals(0, activityStockService.getAvailableStock(ACTIVITY_ID));
            assertEquals(50L, stringRedisTemplate.opsForSet().size(
                    activityStockService.getPurchasedUsersKey(ACTIVITY_ID)));
        } finally {
            pool.shutdownNow();
        }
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
