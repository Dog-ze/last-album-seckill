package com.album.last.activity.service;

import lombok.AllArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@AllArgsConstructor
public class ActivityStockService {

    private static final String STOCK_KEY_PREFIX = "seckill:activity:stock:";
    private static final String PURCHASED_USER_KEY_PREFIX =
            "seckill:activity:purchased-users:";

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 活动发布时初始化 Redis 库存。
     * 同时清除旧的抢购用户记录，避免重新发布时受到旧数据影响。
     */
    public void initializeStock(Long activityId, Integer stock) {
        stringRedisTemplate.opsForValue().set(
                getStockKey(activityId),
                String.valueOf(stock)
        );

        stringRedisTemplate.delete(getPurchasedUsersKey(activityId));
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
        return STOCK_KEY_PREFIX + activityId;
    }

    /**
     * 已成功占用抢购资格的用户集合 Redis Key。
     */
    public String getPurchasedUsersKey(Long activityId) {
        return PURCHASED_USER_KEY_PREFIX + activityId;
    }
    public java.util.Map<Long, Integer> getAvailableStocks(java.util.List<Long> ids) {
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
