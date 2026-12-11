package com.album.last.activity.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import lombok.AllArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@Service
@AllArgsConstructor
public class ActivityStockService {
    private static final DefaultRedisScript<Long> INITIALIZE_STOCK = new DefaultRedisScript<>("""
            redis.call('SET', KEYS[1], ARGV[1])
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);

    private final SeckillRedisKeys redisKeys;
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 活动发布时初始化 Redis 库存。
     * 同时清除旧的抢购用户记录，避免重新发布时受到旧数据影响。
     */
    public void initializeStock(Long activityId, Integer stock) {
        if (stock == null || stock < 0) {
            throw new IllegalArgumentException("活动库存必须是非负整数");
        }
        Long result = stringRedisTemplate.execute(INITIALIZE_STOCK,
                List.of(getStockKey(activityId), getPurchasedUsersKey(activityId)), stock.toString());
        if (!Long.valueOf(1L).equals(result)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "未能确认活动库存初始化成功");
        }
    }

    /**
     * 获取 Redis 中的实时可售库存。
     */
    public Integer getAvailableStock(Long activityId) {
        String stockValue = stringRedisTemplate
                .opsForValue()
                .get(getStockKey(activityId));

        if (stockValue == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "活动库存暂未初始化"
            );
        }

        try {
            return Integer.valueOf(stockValue);
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "活动库存数据异常"
            );
        }
    }

    /**
     * 活动库存 Redis Key。
     */
    public String getStockKey(Long activityId) {
        return redisKeys.stock(activityId);
    }

    /**
     * 已成功占用抢购资格的用户集合 Redis Key。
     */
    public String getPurchasedUsersKey(Long activityId) {
        return redisKeys.purchasedUsers(activityId);
    }
    public Map<Long, Integer> getStocksForDisplay(List<Long> activityIds) {
        try {
            return getAvailableStocks(activityIds);
        } catch (DataAccessException unavailable) {
            return Map.of();
        }
    }

    public Map<Long, Integer> getAvailableStocks(List<Long> ids) {
        java.util.Map<Long, Integer> result = new java.util.HashMap<>();
        if (ids.isEmpty()) return result;
        var values = stringRedisTemplate.opsForValue().multiGet(ids.stream().map(this::getStockKey).toList());
        if (values == null) return result;
        for (int i = 0; i < ids.size(); i++) {
            try { if (values.get(i) != null) result.put(ids.get(i), Integer.valueOf(values.get(i))); }
            catch (NumberFormatException invalid) { /* Display unknown stock, never zero. */ }
        }
        return result;
    }
}
