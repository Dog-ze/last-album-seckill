package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.ActivityRepository;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.order.*;
import com.album.last.order.seckill.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.*;

/** Close only when the whole activity already agrees with committed orders.
 * No guessed refund: a mismatch is reported without changing stock. */
@Service @RequiredArgsConstructor @Slf4j
public class ReviewedRequestClosureService {
    private final SeckillRedisKeys redisKeys;
    private final SeckillRequestRepository requests;
    private final ActivityRepository activities;
    private final EntityManager em;
    private final StringRedisTemplate redis;
    private final ActivityStockService stock;
    private static final int MAX_REQUESTS = 500;
    // ARGV: expected stock, user count, expected users, cancellation identities.
    private static final DefaultRedisScript<Long> VERIFY_AND_FENCE = new DefaultRedisScript<>("""
        if redis.call('TYPE', KEYS[1]).ok ~= 'string' or redis.call('GET', KEYS[1]) ~= ARGV[1] then return -1 end
        local t = redis.call('TYPE', KEYS[2]).ok
        local users = tonumber(ARGV[2])
        if t ~= 'none' and t ~= 'set' then return -2 end
        if redis.call('SCARD', KEYS[2]) ~= users then return -2 end
        for i = 3, users + 2 do
            if redis.call('SISMEMBER', KEYS[2], ARGV[i]) ~= 1 then return -2 end
        end
        -- Validate every ledger before writing any of them. Lua errors do not roll back writes.
        for i = 3, #KEYS do
            local rt = redis.call('TYPE', KEYS[i]).ok
            if rt ~= 'none' and rt ~= 'string' then return -3 end
        end
        for i = 3, #KEYS do redis.call('SET', KEYS[i], ARGV[users + i]) end
        return 1
        """, Long.class);

    /** Compatibility entry: all paused requests for the activity are reviewed together. */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 15)
    public void close(String id, Long adminId, String reason) {
        var request = requests.findByRequestId(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (request.isTerminal()) return;
        Long activityId = request.getActivityId();
        // Do not retain an unlocked entity snapshot while waiting for batch locks.
        em.clear();
        closeBatch(activityId, adminId, reason);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED, timeout = 15)
    public int closeActivity(Long activityId, Long adminId, String reason) {
        return closeBatch(activityId, adminId, reason);
    }

    private int closeBatch(Long activityId, Long adminId, String reason) {
        if (activityId == null || activityId <= 0 || reason == null || reason.isBlank() || reason.length() > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写有效活动编号和200字以内的核对说明");
        // Existing compensation/reservation paths lock request -> activity.
        // Keep that order, and order requests by id, to avoid inverted-lock deadlocks.
        var batch = em.createQuery("select r from SeckillRequestEntity r where r.activityId = :a and r.status in :s order by r.id", SeckillRequestEntity.class)
                .setParameter("a", activityId).setParameter("s", List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING))
                .setMaxResults(MAX_REQUESTS + 1).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
                .setHint("jakarta.persistence.lock.timeout", 5000).getResultList();
        if (batch.size() > MAX_REQUESTS) reject("待处理请求超过500条，请分活动排查后再处理");
        for (var r : batch) {
            if (!Boolean.TRUE.equals(r.getReviewRequired()) || r.getStatus() != SeckillRequestStatus.COMPENSATING)
                reject("活动仍有正在处理的请求，请等待其完成后再批量结案");
            r.requireNoOrder();
        }
        var activity = activities.findByIdForUpdate(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        if (!activity.isMaintenanceEnabled()) reject("请先开启活动维护，再核对结案");
        if (batch.isEmpty()) return 0;
        Long remaining = em.createQuery("select count(r) from SeckillRequestEntity r where r.activityId = :a and r.status in :s", Long.class)
                .setParameter("a", activityId).setParameter("s", List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING)).getSingleResult();
        if (remaining != batch.size()) reject("活动请求已发生变化，请刷新后重新核对");
        Long unfinished = em.createQuery("select count(t) from OrderFollowupTask t where t.activityId = :a and t.completed = false", Long.class)
                .setParameter("a", activityId).getSingleResult();
        if (unfinished != 0) reject("活动仍有资格交接任务，请先完成交接");
        var orders = em.createQuery("select o from OrderEntity o where o.activityId = :a and o.status in :s", OrderEntity.class)
                .setParameter("a", activityId).setParameter("s", List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID))
                .setMaxResults(5001).getResultList();
        if (orders.size() > 5000 || orders.stream().anyMatch(o -> o.getStatus() != OrderStatus.PAID || !Integer.valueOf(1).equals(o.getQuantity()) || o.getUserId() == null))
            reject("存在待支付订单或异常订单，请先处理后再结案");
        var users = orders.stream().map(o -> o.getUserId().toString()).distinct().sorted().toList();
        if (users.size() != orders.size() || activity.getTotalStock() == null || activity.getTotalStock() < orders.size()) reject("订单占用与总库存不一致");
        var keys = new ArrayList<String>();
        keys.add(stock.getStockKey(activityId)); keys.add(stock.getPurchasedUsersKey(activityId));
        var args = new ArrayList<String>();
        args.add(String.valueOf(activity.getTotalStock() - orders.size()));
        args.add(String.valueOf(users.size())); args.addAll(users);
        for (var r : batch) {
            keys.add(redisKeys.reservation(activityId, r.getRequestId()));
            args.add("CANCELLED:" + activityId + ":" + r.getUserId());
        }
        Long result = redis.execute(VERIFY_AND_FENCE, keys, args.toArray());
        if (!Long.valueOf(1).equals(result)) reject("库存或资格尚未与有效订单对齐，请先通过维护流程核对修正；本次未修改库存");
        // If the database commit fails, the cancellation ledgers remain. Retrying
        // verifies the same inventory and safely repeats the entire batch.
        for (var r : batch) {
            r.setStatus(SeckillRequestStatus.FAILED); r.setReviewRequired(false);
            r.setRecoveryError("Reviewed batch closure: " + reason.strip());
            r.setFailureReason("已人工核对结案，可重新尝试购买");
            OrderAudit.committed(log, "REQUEST_REVIEWED_CLOSED", r.getRequestId(), null, activityId, r.getUserId(), "adminId=" + adminId + ",reason=" + reason.strip());
        }
        return batch.size();
    }
    private static void reject(String message) { throw new ResponseStatusException(HttpStatus.CONFLICT, message); }
}
