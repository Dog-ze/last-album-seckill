package com.album.last.activity.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.seckill.SeckillRequestEntity;
import com.album.last.order.seckill.SeckillRequestStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ActivityRepairPlanService {
    private final SeckillRedisKeys redisKeys;
    private static final int MAX_RECORDS = 5000;
    private final ActivityRepository activityRepository;
    private final EntityManager entityManager;
    private final StringRedisTemplate redis;
    private final ActivityStockService stockService;

    /** 只读 Lua；单次读取 Redis，数据库与 Redis 之间仍不是原子快照。 */
    @SuppressWarnings("rawtypes")
    private static final DefaultRedisScript<List> READ_SCRIPT = new DefaultRedisScript<>("""
            local stockType = redis.call('TYPE', KEYS[1]).ok
            local usersType = redis.call('TYPE', KEYS[2]).ok
            local stockValue = ''
            local count = 0
            local members = {}
            local markers = {}
            if stockType == 'string' then stockValue = redis.call('GET', KEYS[1]) end
            if usersType == 'set' then
                count = redis.call('SCARD', KEYS[2])
                if count <= tonumber(ARGV[1]) then members = redis.call('SMEMBERS', KEYS[2]) end
            end
            for i = 3, #KEYS do markers[#markers + 1] = redis.call('EXISTS', KEYS[i]) end
            return {stockType, stockValue, usersType, tostring(count), members, markers}
            """, List.class);

    /** 仅输出检查方案，不授予执行修复的权限，也不修改任何业务数据。 */
    @Transactional(readOnly = true)
    public RepairPlan generate(LoginUser loginUser, Long activityId) {
        if (loginUser == null || loginUser.getRole() != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有管理员可以生成修复方案");
        }
        if (activityId == null || activityId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "活动编号必须大于0");
        }
        ActivityEntity activity = activityRepository.findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "活动不存在"));
        List<OrderEntity> orders = readOrders(activityId);
        List<SeckillRequestEntity> processing = readProcessing(activityId);
        List<OrderFollowupTask> tasks = readTasks(activityId);
        List<WaitlistEntryEntity> entries = readWaitlist(activityId);
        List<String> blockers = new ArrayList<>();
        if (!activity.isMaintenanceEnabled()) blockers.add("活动尚未开启维护，请先暂停新抢购和加入候补");
        if (orders.size() > MAX_RECORDS || processing.size() > MAX_RECORDS
                || tasks.size() > MAX_RECORDS || entries.size() > MAX_RECORDS) {
            blockers.add("相关记录超过本次检查上限，不能使用截断数据计算修复方案");
            return new RepairPlan(activityId, activity.getName(), activity.isMaintenanceEnabled(),
                    LocalDateTime.now(), "BLOCKED", false, blockers, null, null, List.of(),
                    List.of("本次未计算建议库存和资格，请扩大核对范围后重新检查"));
        }
        RedisSnapshot snapshot = readRedis(activityId, tasks);
        boolean validUsersType = Set.of("none", "set").contains(snapshot.usersType());
        if (!Set.of("none", "string").contains(snapshot.stockType())) {
            blockers.add("Redis 库存键的数据类型异常，需要人工核对");
        }
        if (!validUsersType) blockers.add("Redis 购买资格键的数据类型异常，需要人工核对");
        boolean completeUsers = snapshot.userCount() <= MAX_RECORDS;
        if (!completeUsers) blockers.add("Redis 资格集合超过检查上限，无法完整比较资格差异");
        List<OrderEntity> active = orders.stream().filter(this::isActive).toList();
        long pendingCount = active.stream().filter(o -> o.getStatus() == OrderStatus.PENDING_PAYMENT).count();
        if (pendingCount > 0) blockers.add("存在" + pendingCount + "笔待付款订单，仍可能发生付款、取消或超时处理");
        if (!processing.isEmpty()) blockers.add("存在" + processing.size() + "条处理中抢购请求，暂不能确定最终占用库存");
        boolean validQuantities = active.stream().allMatch(o -> Integer.valueOf(1).equals(o.getQuantity()));
        if (!validQuantities) blockers.add("有效订单存在非单件数量，与当前业务规则不一致");
        boolean validUsers = active.stream().allMatch(o -> o.getUserId() != null && o.getUserId() > 0);
        if (!validUsers) blockers.add("有效订单关联的用户编号异常");
        Set<Long> expectedUsers = active.stream().map(OrderEntity::getUserId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet::new));
        if (expectedUsers.size() != active.size()) blockers.add("有效订单存在用户缺失或同一用户多笔订单，需要先核对");
        long occupied = active.stream().filter(o -> o.getQuantity() != null && o.getQuantity() > 0)
                .mapToLong(OrderEntity::getQuantity).sum();
        Long suggestedStock = null;
        if (activity.getTotalStock() == null || activity.getTotalStock() < 0) {
            blockers.add("活动总库存异常，无法核算建议库存");
        } else if (processing.isEmpty() && validQuantities) {
            long calculated = activity.getTotalStock() - occupied;
            if (calculated < 0) blockers.add("有效订单占用数量超过总库存，不能直接恢复库存");
            else suggestedStock = calculated;
        }

        Map<Long, OrderEntity> orderMap = orders.stream().collect(Collectors.toMap(OrderEntity::getId, o -> o));
        checkWaitlist(entries, active, orderMap, blockers);
        List<TaskSuggestion> suggestions = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            OrderFollowupTask task = tasks.get(i);
            OrderEntity source = orderMap.get(task.getSourceOrderId());
            OrderEntity target = task.getTargetOrderId() == null ? null : orderMap.get(task.getTargetOrderId());
            boolean sourceValid = source != null && Objects.equals(source.getActivityId(), activityId)
                    && Objects.equals(source.getUserId(), task.getFromUserId()) && terminal(source)
                    && Integer.valueOf(1).equals(source.getQuantity());
            boolean targetValid = task.getTargetOrderId() == null ? task.getToUserId() == null
                    : target != null && Objects.equals(target.getActivityId(), activityId)
                    && Objects.equals(target.getUserId(), task.getToUserId()) && terminal(target)
                    && Integer.valueOf(1).equals(target.getQuantity());
            boolean marker = snapshot.doneMarkers().get(i);
            String suggestion;
            if (task.isCompleted() && !task.isRedisDone()) {
                blockers.add("任务 #" + task.getId() + " 完成状态与 Redis 同步状态矛盾");
            }
            if (!sourceValid) {
                blockers.add("任务 #" + task.getId() + " 的原订单状态或关联信息不满足核对条件");
                suggestion = "先核对原订单，不建议直接结束任务";
            } else if (!targetValid) {
                blockers.add("任务 #" + task.getId() + " 的递补订单仍有效、缺失或关联异常");
                suggestion = "保留任务，先核对递补订单及其后续处理";
            } else if (task.isRedisDone()) {
                suggestion = "Redis 已标记同步，核对剩余消息处理，不重复释放库存";
            } else if (marker) {
                suggestion = "Redis 完成标记已存在，核对后同步数据库任务状态，避免重复执行";
            } else {
                suggestion = "原订单及递补链已结束，可纳入整场活动核对；不能单独补资格或增加库存";
            }
            suggestions.add(new TaskSuggestion(task.getId(), task.getSourceOrderId(), task.getTargetOrderId(),
                    task.isRedisDone(), marker, sourceValid && targetValid, suggestion));
        }
        Long currentStock = parseStock(snapshot.stockValue());
        boolean comparableUsers = processing.isEmpty() && completeUsers && validUsersType && validUsers;
        List<String> missing = null;
        List<String> extra = null;
        if (comparableUsers) {
            Set<String> expected = expectedUsers.stream().map(String::valueOf).collect(Collectors.toCollection(TreeSet::new));
            Set<String> actual = new TreeSet<>(snapshot.users());
            missing = expected.stream().filter(user -> !actual.contains(user)).toList();
            extra = actual.stream().filter(user -> !expected.contains(user)).toList();
        }
        boolean differs = suggestedStock != null && !Objects.equals(suggestedStock, currentStock);
        boolean userDifference = comparableUsers && (!missing.isEmpty() || !extra.isEmpty());
        String conclusion = !blockers.isEmpty() ? "BLOCKED"
                : differs || userDifference || !tasks.isEmpty() ? "REVIEW_REQUIRED" : "NO_CHANGE";
        return new RepairPlan(activityId, activity.getName(), activity.isMaintenanceEnabled(), LocalDateTime.now(),
                conclusion, false, blockers.stream().distinct().toList(),
                new StockSummary(activity.getTotalStock(), occupied, pendingCount, processing.size(),
                        snapshot.stockType(), snapshot.stockValue(), currentStock, suggestedStock),
                new QualificationSummary(validUsersType ? snapshot.userCount() : null, expectedUsers.size(),
                        List.copyOf(expectedUsers), missing, extra), suggestions,
                List.of("建议库存按总库存减去待付款、已付款订单占用数量计算",
                        "处理中请求存在时，不计算最终建议库存和资格差异",
                        "缺失或多余资格是相对订单核算目标而言，不能直接据此执行增删",
                        "维护只暂停新入口，已有请求、付款、退款和自动任务仍可能继续",
                        "本结果为只读快照，不提供执行授权；后续执行修复前必须重新核对"));
    }

    private List<OrderEntity> readOrders(Long id) {
        return entityManager.createQuery("select o from OrderEntity o where o.activityId = :activityId order by o.id", OrderEntity.class)
                .setParameter("activityId", id).setMaxResults(MAX_RECORDS + 1).getResultList();
    }
    private List<SeckillRequestEntity> readProcessing(Long id) {
        return entityManager.createQuery("select r from SeckillRequestEntity r where r.activityId = :activityId and r.status in :statuses order by r.id", SeckillRequestEntity.class)
                .setParameter("activityId", id).setParameter("statuses", java.util.List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING))
                .setMaxResults(MAX_RECORDS + 1).getResultList();
    }
    private List<OrderFollowupTask> readTasks(Long id) {
        return entityManager.createQuery("select t from OrderFollowupTask t where t.activityId = :activityId and (t.completed = false or t.redisDone = false) order by t.id", OrderFollowupTask.class)
                .setParameter("activityId", id).setMaxResults(MAX_RECORDS + 1).getResultList();
    }
    private List<WaitlistEntryEntity> readWaitlist(Long id) {
        return entityManager.createQuery("select w from WaitlistEntryEntity w where w.activityId = :activityId and w.status in :statuses order by w.id", WaitlistEntryEntity.class)
                .setParameter("activityId", id).setParameter("statuses", List.of(WaitlistStatus.OFFERED, WaitlistStatus.FULFILLED))
                .setMaxResults(MAX_RECORDS + 1).getResultList();
    }

    private void checkWaitlist(List<WaitlistEntryEntity> entries, List<OrderEntity> active,
                               Map<Long, OrderEntity> orders, List<String> blockers) {
        for (WaitlistEntryEntity entry : entries) {
            OrderEntity order = entry.getOrderId() == null ? null : orders.get(entry.getOrderId());
            if (!matchesWaitlist(entry, order)) blockers.add("候补记录 #" + entry.getId() + " 与关联订单状态不一致");
        }
        for (OrderEntity order : active) {
            if (order.getSource() == OrderSource.WAITLIST
                    && entries.stream().filter(e -> Objects.equals(e.getOrderId(), order.getId()))
                    .filter(e -> matchesWaitlist(e, order)).count() != 1) {
                blockers.add("有效候补订单 #" + order.getId() + " 缺少唯一且匹配的候补记录");
            }
        }
    }
    private boolean matchesWaitlist(WaitlistEntryEntity entry, OrderEntity order) {
        return order != null && order.getSource() == OrderSource.WAITLIST
                && Objects.equals(order.getUserId(), entry.getUserId())
                && Objects.equals(order.getActivityId(), entry.getActivityId())
                && (entry.getStatus() == WaitlistStatus.OFFERED
                    ? order.getStatus() == OrderStatus.PENDING_PAYMENT : order.getStatus() == OrderStatus.PAID);
    }
    private boolean isActive(OrderEntity o) { return o.getStatus() == OrderStatus.PENDING_PAYMENT || o.getStatus() == OrderStatus.PAID; }
    private boolean terminal(OrderEntity o) { return o.getStatus() == OrderStatus.CLOSED || o.getStatus() == OrderStatus.REFUNDED; }
    private Long parseStock(String value) {
        if (value == null || value.isEmpty()) return null;
        try { return Long.valueOf(value); } catch (NumberFormatException e) { return null; }
    }

    private RedisSnapshot readRedis(Long id, List<OrderFollowupTask> tasks) {
        List<String> keys = new ArrayList<>();
        keys.add(stockService.getStockKey(id)); keys.add(stockService.getPurchasedUsersKey(id));
        for (var task : tasks) keys.add(redisKeys.followup(task.getActivityId(), task.getSourceOrderId()));
        try {
            List<?> values = redis.execute(READ_SCRIPT, keys, String.valueOf(MAX_RECORDS));
            if (values == null || values.size() != 6 || !(values.get(4) instanceof List<?> members)
                    || !(values.get(5) instanceof List<?> markers) || markers.size() != tasks.size()) {
                throw new IllegalArgumentException("Invalid snapshot");
            }
            long count = Long.parseLong(String.valueOf(values.get(3)));
            if (count < 0 || count <= MAX_RECORDS && members.size() != count) {
                throw new IllegalArgumentException("Incomplete membership snapshot");
            }
            return new RedisSnapshot(String.valueOf(values.get(0)), String.valueOf(values.get(1)),
                    String.valueOf(values.get(2)), count, members.stream().map(String::valueOf).toList(),
                    markers.stream().map(v -> "1".equals(String.valueOf(v))).toList());
        } catch (DataAccessException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Redis 暂时不可用或检查结果异常，无法生成完整修复方案");
        }
    }
    private record RedisSnapshot(String stockType, String stockValue, String usersType, long userCount,
                                 List<String> users, List<Boolean> doneMarkers) {}
    public record RepairPlan(Long activityId, String activityName, boolean maintenanceEnabled, LocalDateTime generatedAt,
                              String conclusion, boolean executable, List<String> blockers, StockSummary stock,
                              QualificationSummary qualification, List<TaskSuggestion> tasks, List<String> notes) {}
    public record StockSummary(Integer totalStock, long occupiedQuantity, long pendingOrderCount,
                                long processingRequestCount, String redisType, String redisRawValue,
                                Long currentStock, Long suggestedStock) {}
    public record QualificationSummary(Long currentUserCount, long expectedUserCount, List<Long> expectedUserIds,
                                        List<String> missingUserIds, List<String> extraUserIds) {}
    public record TaskSuggestion(Long taskId, Long sourceOrderId, Long targetOrderId, boolean redisDone,
                                 boolean redisMarkerExists, boolean terminalOrderChain, String suggestion) {}
}
