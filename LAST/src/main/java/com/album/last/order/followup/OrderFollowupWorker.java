package com.album.last.order.followup;

import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderFollowupWorker {
    private final OrderFollowupTaskRepository tasks;
    private final OrderRepository orders;
    private final OrderFollowupRedis redis;
    private final OrderFollowupMessage messages;
    private final ActivityRepository activities;

    /**
     * 执行订单后续任务。
     *
     * 1. 将原订单的库存释放到 Redis。
     * 2. 如果有候补订单，创建新的待付款订单，并发送延时消息。
     *
     * 每次只锁一条任务，进程退出时数据库锁会自动释放。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(Long id) {
        OrderFollowupTask task = tasks.findByIdForUpdate(id).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        if (task == null || Boolean.TRUE.equals(task.getPlanningPending()) || Boolean.TRUE.equals(task.getReviewRequired()) || task.isCompleted() || task.getNextRetryAt().isAfter(now)) return;
        // 上一次 A -> B 还没有同步到 Redis 时，不能先执行 B -> C。
        if (tasks.existsByTargetOrderIdAndRedisDoneFalse(task.getSourceOrderId())) return;
        try {
            // 1. 将原订单的库存释放到 Redis。
            if (!task.isRedisDone()) {
                // 无候补的释放必须与加入候补互斥，防止先检查无候补、后加入候补。
                if (task.getTargetOrderId() == null) {
                    activities.findByIdForUpdate(task.getActivityId())
                            .orElseThrow(() -> new IllegalStateException("活动不存在"));
                }
                redis.execute(task);
                task.setRedisDone(true);
            }
            // 2. 如果有候补订单，创建新的待付款订单，并发送延时消息。
            if (!task.isMessageDone()) {
                OrderEntity target = orders.findById(task.getTargetOrderId())
                        .orElseThrow(() -> new IllegalStateException("候补订单不存在"));
                if (target.getStatus() == OrderStatus.PENDING_PAYMENT
                        && LocalDateTime.now().isBefore(target.getPaymentDeadline())) {
                    messages.sendTimeout(target, task.getId());
                }
                task.setMessageDone(true);
            }
            task.setCompleted(true);
            com.album.last.order.service.OrderAudit.committed(log, "FOLLOWUP_FINISHED", null, task.getSourceOrderId(), task.getActivityId(), task.getFromUserId(), "taskId=" + id + ",targetOrderId=" + task.getTargetOrderId());
            task.setLastError(null);
        } catch (RuntimeException e) {
            FollowupRecoveryService.record(task, e);
        }
        tasks.save(task);
    }
}
