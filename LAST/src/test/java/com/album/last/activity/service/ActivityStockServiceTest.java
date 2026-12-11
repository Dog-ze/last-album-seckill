package com.album.last.activity.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.springframework.data.redis.core.script.RedisScript;
import org.mockito.ArgumentMatchers;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityStockServiceTest {
    @org.mockito.Spy SeckillRedisKeys redisKeys = new SeckillRedisKeys(false);

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private ActivityStockService activityStockService;

    @Test
    void initializingStockClearsPreviousPurchasedUsers() {
        var keys = List.of("seckill:activity:stock:10", "seckill:activity:purchased-users:10");
        when(stringRedisTemplate.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(keys), eq("50")))
                .thenReturn(1L);

        activityStockService.initializeStock(10L, 50);

        org.mockito.Mockito.verify(stringRedisTemplate)
                .execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(keys), eq("50"));
        verifyNoMoreInteractions(stringRedisTemplate);
    }

    @Test
    void missingAcknowledgementFailsPublication() {
        var error = assertThrows(ResponseStatusException.class,
                () -> activityStockService.initializeStock(10L, 2));
        assertEquals(503, error.getStatusCode().value());
    }

    @Test
    void returnsCurrentStockWhenRedisContainsANumber() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("seckill:activity:stock:10"))
                .thenReturn("8");

        Integer stock = activityStockService.getAvailableStock(10L);

        assertEquals(8, stock);
    }

    @Test
    void reportsUnavailableWhenStockHasNotBeenInitialized() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("seckill:activity:stock:10"))
                .thenReturn(null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> activityStockService.getAvailableStock(10L)
        );

        assertEquals("活动库存暂未初始化", exception.getReason());
    }

    @Test
    void reportsUnavailableWhenStockValueIsInvalid() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("seckill:activity:stock:10"))
                .thenReturn("not-a-number");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> activityStockService.getAvailableStock(10L)
        );

        assertEquals("活动库存数据异常", exception.getReason());
    }
}
