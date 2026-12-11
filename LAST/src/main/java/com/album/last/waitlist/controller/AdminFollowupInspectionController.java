package com.album.last.waitlist.controller;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.common.ApiResponse;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupTask;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/admin/waitlist")
@RequiredArgsConstructor
public class AdminFollowupInspectionController {
    private final SeckillRedisKeys redisKeys;
    private static final int MAX_ORDER_RESULTS = 100;
    private final OrderFollowupTaskRepository taskRepository;
    private final ActivityRepository activityRepository;
    private final OrderRepository orderRepository;
    private final ActivityStockService activityStockService;
    private final StringRedisTemplate redisTemplate;
    private final EntityManager entityManager;

    /** 只读诊断；数据库与 Redis 的读取不是同一时刻的原子快照。 */
    @GetMapping("/records/{taskId}/inspection")
    @Transactional(readOnly = true)
    public ApiResponse<FollowupInspectionResponse> inspect(@PathVariable("taskId") Long taskId) {
        if (taskId == null || taskId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务编号必须大于 0");
        OrderFollowupTask task = taskRepository.findById(taskId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "递补任务不存在"));
        ActivityEntity activity = activityRepository.findById(task.getActivityId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "递补任务关联的活动不存在"));
        OrderEntity source = orderRepository.findById(task.getSourceOrderId()).orElse(null);
        OrderEntity target = task.getTargetOrderId() == null ? null : orderRepository.findById(task.getTargetOrderId()).orElse(null);
        List<OrderFollowupTask> previous = entityManager.createQuery("select t from OrderFollowupTask t where t.targetOrderId = :sourceOrderId order by t.id asc", OrderFollowupTask.class)
                .setParameter("sourceOrderId", task.getSourceOrderId()).getResultList();
        List<OrderFollowupTask> next = task.getTargetOrderId() == null ? List.of() : entityManager.createQuery("select t from OrderFollowupTask t where t.sourceOrderId = :targetOrderId order by t.id asc", OrderFollowupTask.class)
                .setParameter("targetOrderId", task.getTargetOrderId()).getResultList();
        List<OrderStatus> statuses = List.of(OrderStatus.PENDING_PAYMENT, OrderStatus.PAID);
        Long count = entityManager.createQuery("select count(o) from OrderEntity o where o.activityId = :activityId and o.status in :statuses", Long.class)
                .setParameter("activityId", task.getActivityId()).setParameter("statuses", statuses).getSingleResult();
        List<OrderEntity> active = entityManager.createQuery("select o from OrderEntity o where o.activityId = :activityId and o.status in :statuses order by o.id desc", OrderEntity.class)
                .setParameter("activityId", task.getActivityId()).setParameter("statuses", statuses).setMaxResults(MAX_ORDER_RESULTS).getResultList();
        RedisInspection redis = readRedis(task);
        return ApiResponse.success(new FollowupInspectionResponse(LocalDateTime.now(), toTaskInfo(task),
                new ActivityInfo(activity.getId(), activity.getName(), activity.getStatus().name(), activity.getTotalStock(), activity.getAvailableStock()),
                toOrderInfo(source), toOrderInfo(target), redis, previous.stream().map(this::toTaskInfo).toList(),
                next.stream().map(this::toTaskInfo).toList(), active.stream().map(this::toOrderInfo).toList(), count,
                count > MAX_ORDER_RESULTS, "本结果用于排查，不代表库存已完成核对。数据库和 Redis 可能在检查期间发生变化，请勿直接根据结果自动修改库存或任务状态。"));
    }

    private RedisInspection readRedis(OrderFollowupTask task) {
        try {
            String stockKey = activityStockService.getStockKey(task.getActivityId());
            String usersKey = activityStockService.getPurchasedUsersKey(task.getActivityId());
            String value = redisTemplate.opsForValue().get(stockKey);
            Boolean from = redisTemplate.opsForSet().isMember(usersKey, String.valueOf(task.getFromUserId()));
            Boolean to = task.getToUserId() == null ? null : redisTemplate.opsForSet().isMember(usersKey, String.valueOf(task.getToUserId()));
            Boolean done = redisTemplate.hasKey(redisKeys.followup(task.getActivityId(), task.getSourceOrderId()));
            return new RedisInspection(value != null, value, task.getFromUserId(), from, task.getToUserId(), to, done);
        } catch (RedisConnectionFailureException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Redis 暂时不可用，无法检查库存和资格", e);
        }
    }
    private TaskInfo toTaskInfo(OrderFollowupTask t) {
        return new TaskInfo(t.getId(), t.getActivityId(), t.getSourceOrderId(), t.getTargetOrderId(), t.getFromUserId(), t.getToUserId(),
                t.isRedisDone(), t.isMessageDone(), t.isCompleted(), t.getRetryCount(), t.getNextRetryAt(), t.getLastError(), t.getCreatedAt(), t.getUpdatedAt());
    }
    private OrderInfo toOrderInfo(OrderEntity o) {
        if (o == null) return null;
        return new OrderInfo(o.getId(), o.getOrderNo(), o.getActivityId(), o.getUserId(), o.getStatus().name(), o.getSource().name(), o.getQuantity(), o.getPaymentDeadline(), o.getCreatedAt());
    }
    public record FollowupInspectionResponse(LocalDateTime inspectedAt, TaskInfo task, ActivityInfo activity, OrderInfo sourceOrder,
            OrderInfo targetOrder, RedisInspection redis, List<TaskInfo> previousTasks, List<TaskInfo> nextTasks,
            List<OrderInfo> activeOrders, long activeOrderCount, boolean activeOrdersTruncated, String notice) {}
    public record ActivityInfo(Long id, String name, String status, Integer totalStock, Integer databaseAvailableStock) {}
    public record OrderInfo(Long id, String orderNo, Long activityId, Long userId, String status, String source, Integer quantity, LocalDateTime paymentDeadline, LocalDateTime createdAt) {}
    public record TaskInfo(Long id, Long activityId, Long sourceOrderId, Long targetOrderId, Long fromUserId, Long toUserId,
            boolean redisDone, boolean messageDone, boolean completed, int retryCount, LocalDateTime nextRetryAt, String lastError, LocalDateTime createdAt, LocalDateTime updatedAt) {}
    public record RedisInspection(boolean stockKeyExists, String redisStockValue, Long sourceUserId, Boolean sourceUserHasQualification,
            Long targetUserId, Boolean targetUserHasQualification, Boolean taskDoneMarkerExists) {}
}
