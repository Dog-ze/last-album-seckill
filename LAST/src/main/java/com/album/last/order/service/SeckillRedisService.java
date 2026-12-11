package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.seckill.SeckillRedisResult;
import lombok.AllArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@lombok.extern.slf4j.Slf4j
@Service
@AllArgsConstructor
public class SeckillRedisService {
    private final SeckillRedisKeys redisKeys;

    // KEYS: stock, qualification, own marker, other-type marker.
    // ARGV: user, keep qualification, expected marker, duplicate?, read-only?
    private static final String REQUEST_ROLLBACK_LUA = """
            if redis.call('EXISTS', KEYS[4]) == 1 then return -3 end
            local markerType = redis.call('TYPE', KEYS[3]).ok
            if markerType ~= 'none' and markerType ~= 'string' then return -3 end
            local marker = redis.call('GET', KEYS[3])
            if marker then
                if marker == ARGV[3] or (ARGV[4] == '1' and marker == '1') then return 2 end
                return -3
            end
            if ARGV[5] == '1' then return 0 end
            if ARGV[6] == '1' then
                local reservationType = redis.call('TYPE', KEYS[5]).ok
                if reservationType ~= 'none' and reservationType ~= 'string' then return -4 end
                local reservation = redis.call('GET', KEYS[5])
                if not reservation then
                    if ARGV[9] == '1' then return -6 end
                    if ARGV[2] == '0' and redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return -6 end
                    -- No reservation was made. Fence any delayed reservation without touching stock/users.
                    redis.call('SET', KEYS[5], ARGV[8])
                    redis.call('SET', KEYS[3], ARGV[3])
                    return 1
                end
                if reservation ~= ARGV[7] then return -4 end
                if ARGV[4] == '0' and ARGV[2] == '1' then return -4 end
            end
            if redis.call('TYPE', KEYS[1]).ok ~= 'string' then return -1 end
            local stock = redis.call('GET', KEYS[1])
            if not string.match(stock, '^%d+$') or (#stock > 1 and string.sub(stock, 1, 1) == '0')
                or #stock > 10 or tonumber(stock) >= 2147483647 then return -1 end
            local usersType = redis.call('TYPE', KEYS[2]).ok
            if usersType ~= 'none' and usersType ~= 'set' then return -2 end
            if (ARGV[4] == '0' or ARGV[2] == '1')
                and redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 0 then return -2 end
            if ARGV[2] == '0' then redis.call('SREM', KEYS[2], ARGV[1]) end
            redis.call('INCR', KEYS[1])
            if ARGV[6] == '1' then redis.call('SET', KEYS[5], ARGV[8]) end
            redis.call('SET', KEYS[3], ARGV[3])
            return 1
            """;

    private static final String TRACKED_RESERVATION_LUA = """
            local reservationType = redis.call('TYPE', KEYS[3]).ok
            if reservationType ~= 'none' and reservationType ~= 'string' then return -4 end
            local reservation = redis.call('GET', KEYS[3])
            if reservation then
                if reservation == ARGV[2] then return 1 end
                if reservation == ARGV[3] then return -5 end
                return -4
            end
            if redis.call('EXISTS', KEYS[4]) == 1 or redis.call('EXISTS', KEYS[5]) == 1 then return -5 end
            local usersType = redis.call('TYPE', KEYS[2]).ok
            if usersType ~= 'none' and usersType ~= 'set' then return -4 end
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return 2 end
            if redis.call('TYPE', KEYS[1]).ok == 'none' then return -1 end
            if redis.call('TYPE', KEYS[1]).ok ~= 'string' then return -4 end
            local stock = redis.call('GET', KEYS[1])
            if not string.match(stock, '^%d+$')
                or (#stock > 1 and string.sub(stock, 1, 1) == '0')
                or #stock > 10 or tonumber(stock) > 2147483647 then return -4 end
            if tonumber(stock) == 0 then return 0 end
            redis.call('DECR', KEYS[1])
            redis.call('SADD', KEYS[2], ARGV[1])
            redis.call('SET', KEYS[3], ARGV[2])
            return 1
            """;

    private static final DefaultRedisScript<Long> SOLD_OUT_CHECK = new DefaultRedisScript<>("""
            if redis.call('TYPE', KEYS[1]).ok ~= 'string' then return 0 end
            if redis.call('GET', KEYS[1]) ~= '0' then return 0 end

            local usersType = redis.call('TYPE', KEYS[2]).ok
            if usersType ~= 'none' and usersType ~= 'set' then return 0 end
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return 0 end
            return 1
            """, Long.class);

    boolean isDefinitelySoldOut(Long activityId, Long userId) {
        try {
            Long result = stringRedisTemplate.execute(
                    SOLD_OUT_CHECK,
                    List.of(activityStockService.getStockKey(activityId),
                            activityStockService.getPurchasedUsersKey(activityId)),
                    userId.toString());
            return Long.valueOf(1L).equals(result);
        } catch (DataAccessException unavailable) {
            // Fall back to the reservation path and its existing error handling.
            return false;
        }
    }

    // Production callers must pass through DurableReservationService.
    SeckillRedisResult trySeckill(String requestId, Long activityId, Long userId) {
        new com.album.last.order.seckill.message.SeckillMessage(requestId, activityId, userId).validate();
        String identity = activityId + ":" + userId;
        Long result = stringRedisTemplate.execute(new DefaultRedisScript<>(TRACKED_RESERVATION_LUA, Long.class),
                List.of(activityStockService.getStockKey(activityId), activityStockService.getPurchasedUsersKey(activityId),
                        redisKeys.reservation(activityId, requestId), redisKeys.rollback(activityId, requestId, false),
                        redisKeys.rollback(activityId, requestId, true)),
                userId.toString(), "RESERVED:" + identity, "CANCELLED:" + identity);
        if (result == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "预占结果未知，请查询请求状态");
        return switch (result.intValue()) {
            case 1 -> SeckillRedisResult.SUCCESS;
            case 0 -> SeckillRedisResult.SOLD_OUT;
            case 2 -> SeckillRedisResult.DUPLICATE;
            case -1 -> SeckillRedisResult.STOCK_NOT_INITIALIZED;
            default -> throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "预占已取消或数据异常");
        };
    }

    public void rollbackTrackedRequest(String requestId, Long activityId, Long userId,
                                       boolean duplicate, boolean keepQualification, boolean confirmed) {
        executeRequestRollback(requestId, activityId, userId, duplicate, keepQualification, false, true, confirmed);
    }

    public void rollbackRequest(String requestId, Long activityId, Long userId) {
        executeRequestRollback(requestId, activityId, userId, false, false, false);
    }

    public void rollbackDuplicateRequest(String requestId, Long activityId, Long userId, boolean keepQualification) {
        executeRequestRollback(requestId, activityId, userId, true, keepQualification, false);
    }

    public boolean isRequestRollbackDone(String requestId, Long activityId, Long userId, boolean duplicate) {
        return executeRequestRollback(requestId, activityId, userId, duplicate, false, true) == 2L;
    }

    private long executeRequestRollback(String requestId, Long activityId, Long userId,
                                        boolean duplicate, boolean keep, boolean readOnly) {
        return executeRequestRollback(requestId, activityId, userId, duplicate, keep, readOnly, false, false);
    }

    private long executeRequestRollback(String requestId, Long activityId, Long userId,
                                        boolean duplicate, boolean keep, boolean readOnly, boolean tracked, boolean confirmed) {
        new com.album.last.order.seckill.message.SeckillMessage(requestId, activityId, userId).validate();
        String normalKey = redisKeys.rollback(activityId, requestId, false);
        String duplicateKey = redisKeys.rollback(activityId, requestId, true);
        String marker = (duplicate ? "DUPLICATE:" : "NORMAL:") + activityId + ":" + userId;
        Long result = stringRedisTemplate.execute(new DefaultRedisScript<>(REQUEST_ROLLBACK_LUA, Long.class),
                List.of(activityStockService.getStockKey(activityId), activityStockService.getPurchasedUsersKey(activityId),
                        duplicate ? duplicateKey : normalKey, duplicate ? normalKey : duplicateKey,
                        redisKeys.reservation(activityId, requestId)),
                userId.toString(), keep ? "1" : "0", marker, duplicate ? "1" : "0", readOnly ? "1" : "0",
                tracked ? "1" : "0", "RESERVED:" + activityId + ":" + userId,
                "CANCELLED:" + activityId + ":" + userId, confirmed ? "1" : "0");
        if (Long.valueOf(-6L).equals(result)) {
            throw new ReconciliationRequiredException("预扣标记缺失，请核对库存和抢购资格");
        }
        if (result == null || !(result == 2L || (!readOnly && result == 1L) || (readOnly && result == 0L))) {
            if (result != null) throw new ReconciliationRequiredException("Request compensation rejected: result=" + result);
            else throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Redis compensation unavailable");
        }
        if (!readOnly) log.info("redisAudit event=REQUEST_ROLLBACK requestId={} activityId={} userId={} type={} keepQualification={} result={}", requestId, activityId, userId, duplicate ? "DUPLICATE" : "NORMAL", keep, result == 1L ? "APPLIED" : "ALREADY_DONE");
        return result;
    }

    private final StringRedisTemplate stringRedisTemplate;
    private final ActivityStockService activityStockService;

}
