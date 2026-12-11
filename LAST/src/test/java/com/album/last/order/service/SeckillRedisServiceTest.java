package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.seckill.SeckillRedisResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SeckillRedisServiceTest {
    @org.mockito.Spy SeckillRedisKeys redisKeys = new SeckillRedisKeys(false);

    private static final Long ACTIVITY_ID = 10L;
    private static final Long USER_ID = 1001L;
    private static final String STOCK_KEY = "seckill:activity:stock:10";
    private static final String PURCHASED_USERS_KEY =
            "seckill:activity:purchased-users:10";

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ActivityStockService activityStockService;

    @InjectMocks
    private SeckillRedisService seckillRedisService;

    @Test
    void returnsSuccessWhenRedisAcceptsTheSeckillRequest() {
        mockRedisResult(1L);

        SeckillRedisResult result = seckillRedisService.trySeckill(
                "tracked-test", ACTIVITY_ID,
                USER_ID
        );

        assertEquals(SeckillRedisResult.SUCCESS, result);
    }

    @Test
    void returnsSoldOutWhenRedisHasNoRemainingStock() {
        mockRedisResult(0L);

        SeckillRedisResult result = seckillRedisService.trySeckill(
                "tracked-test", ACTIVITY_ID,
                USER_ID
        );

        assertEquals(SeckillRedisResult.SOLD_OUT, result);
    }

    @Test
    void returnsDuplicateWhenUserHasAlreadySeckilled() {
        mockRedisResult(2L);

        SeckillRedisResult result = seckillRedisService.trySeckill(
                "tracked-test", ACTIVITY_ID,
                USER_ID
        );

        assertEquals(SeckillRedisResult.DUPLICATE, result);
    }

    @Test
    void returnsStockNotInitializedWhenActivityStockKeyIsMissing() {
        mockRedisResult(-1L);

        SeckillRedisResult result = seckillRedisService.trySeckill(
                "tracked-test", ACTIVITY_ID,
                USER_ID
        );

        assertEquals(SeckillRedisResult.STOCK_NOT_INITIALIZED, result);
    }

    @Test
    void reportsServiceUnavailableWhenRedisDoesNotReturnAResult() {
        mockRedisResult(null);

        assertThrows(
                ResponseStatusException.class,
                () -> seckillRedisService.trySeckill("tracked-test", ACTIVITY_ID, USER_ID)
        );
    }

    @Test
    void reportsServiceUnavailableWhenRedisReturnsAnUnknownCode() {
        mockRedisResult(99L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> seckillRedisService.trySeckill("tracked-test", ACTIVITY_ID, USER_ID)
        );

        assertEquals(503, exception.getStatusCode().value());
    }

    @Test
    void failedPrecheckDefersToTheReservationPath() {
        when(activityStockService.getStockKey(ACTIVITY_ID)).thenReturn(STOCK_KEY);
        when(activityStockService.getPurchasedUsersKey(ACTIVITY_ID)).thenReturn(PURCHASED_USERS_KEY);
        when(stringRedisTemplate.<Long>execute(
                any(), eq(List.of(STOCK_KEY, PURCHASED_USERS_KEY)), eq(USER_ID.toString())))
                .thenThrow(new RedisConnectionFailureException("Redis unavailable"));

        assertFalse(seckillRedisService.isDefinitelySoldOut(ACTIVITY_ID, USER_ID));
    }

    @SuppressWarnings("unchecked")
    private void mockRedisResult(Long redisResult) {
        when(activityStockService.getStockKey(ACTIVITY_ID))
                .thenReturn(STOCK_KEY);
        when(activityStockService.getPurchasedUsersKey(ACTIVITY_ID))
                .thenReturn(PURCHASED_USERS_KEY);

        when(stringRedisTemplate.execute(
                any(DefaultRedisScript.class),
                eq(List.of(STOCK_KEY, PURCHASED_USERS_KEY, "seckill:reservation:tracked-test", "seckill:request-rollback:tracked-test", "seckill:duplicate-rollback:tracked-test")),
                eq(String.valueOf(USER_ID)), eq("RESERVED:10:1001"), eq("CANCELLED:10:1001")
        )).thenReturn(redisResult);
    }
}
