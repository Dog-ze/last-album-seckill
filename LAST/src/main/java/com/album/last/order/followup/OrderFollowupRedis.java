package com.album.last.order.followup;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderFollowupRedis {
    private final SeckillRedisKeys redisKeys;
    private final StringRedisTemplate redis;
    private final ActivityStockService stock;

    /**
     * 执行订单跟进任务，将用户抢购资格从 fromUserId 转移到 toUserId。
     * 该操作在 Redis 中是原子性的，确保不会出现重复转移或库存错误。
     *
     * @param task 订单跟进任务
     */
    /**
     * 1  ：本次处理成功
     * 2  Already completed, proven by the existing marker.
     * -5 Source qualification missing without proof of completion; review required.
     * -1 ：库存数据不存在或不是数字
     * -2 ：已抢购集合的键类型不正确
     * -3 ：候补用户已经在已抢购集合
     * -4 ：完成标记不是 '1'，或标记键类型不正确
     */
    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>("""
            local markerType = redis.call('TYPE', KEYS[3]).ok
            if markerType ~= 'none' and markerType ~= 'string' then return -4 end
            local marker = redis.call('GET', KEYS[3])
            if marker then
                if marker == '1' then return 2 end
                return -4
            end
            if redis.call('TYPE', KEYS[1]).ok ~= 'string' then return -1 end
            local stock = redis.call('GET', KEYS[1])
            if not string.match(stock, '^%d+$')
                or (#stock > 1 and string.sub(stock, 1, 1) == '0')
                or #stock > 10 or tonumber(stock) > 2147483647 then return -1 end
            if ARGV[2] == '' and tonumber(stock) >= 2147483647 then return -1 end
            local usersType = redis.call('TYPE', KEYS[2]).ok
            if usersType ~= 'none' and usersType ~= 'set' then return -2 end
            
            -- Without a completion marker, missing source ownership is a conflict.
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 0 then
                return -5
            end
            
            -- 如果 toUserId 不为空，检查该用户是否已存在于已抢购集合中
            if ARGV[2] ~= '' and redis.call('SISMEMBER', KEYS[2], ARGV[2]) == 1 then
                return -3
            end
            
            -- 将 fromUserId 从已抢购集合中移除
            redis.call('SREM', KEYS[2], ARGV[1])
            
            -- 如果 toUserId 不为空，将其加入已抢购集合
            if ARGV[2] == '' then
                redis.call('INCR', KEYS[1])
            else
                redis.call('SADD', KEYS[2], ARGV[2])
            end
            redis.call('SET', KEYS[3], '1')
            return 1
            """, Long.class);

    /** 标记与库存操作在同一个 Lua 脚本里，重试不会重复执行。 */
    /**
     * 执行订单跟进任务，将用户抢购资格从 fromUserId 转移到 toUserId。
     * 该操作在 Redis 中是原子性的，确保不会出现重复转移或库存错误。
     *
     * @param task 订单跟进任务
     */
    public void execute(OrderFollowupTask task) {
        Long result = redis.execute(SCRIPT, List.of(
                        stock.getStockKey(task.getActivityId()),
                        stock.getPurchasedUsersKey(task.getActivityId()),
                        redisKeys.followup(task.getActivityId(), task.getSourceOrderId())),
                String.valueOf(task.getFromUserId()),
                task.getToUserId() == null ? "" : String.valueOf(task.getToUserId()));
        if (result == null || (result != 1L && result != 2L)) {
            if (result != null) throw new com.album.last.order.service.ReconciliationRequiredException(
                    result == -5L ? "原用户购买资格缺失，且没有交接完成凭据，请核对订单、库存和资格"
                            : "Redis qualification conflict: result=" + result);
            throw new IllegalStateException("Redis qualification update unavailable");
        }
    }
}
