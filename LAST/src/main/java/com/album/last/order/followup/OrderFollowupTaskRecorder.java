package com.album.last.order.followup;

import com.album.last.order.OrderEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderFollowupTaskRecorder {
    private final OrderFollowupTaskRepository tasks;

    /**
     * 记录订单跟进任务。
     *
     * @param source 原订单
     * @param target 新订单，如果没有新订单则为 null
     */
    /** 与关闭订单、新候补订单处于同一个数据库事务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(OrderEntity source, OrderEntity target) {
        OrderFollowupTask task = tasks.findBySourceOrderId(source.getId()).orElseGet(OrderFollowupTask::new);
        if (task.isCompleted() || task.isRedisDone()) throw new IllegalStateException("Handoff already executed");
        task.setPlanningPending(false);
        task.setSourceOrderId(source.getId());
        task.setActivityId(source.getActivityId());
        task.setFromUserId(source.getUserId());
        if (target == null) {
            task.setMessageDone(true);
        } else {
            task.setMessageDone(false);
            task.setTargetOrderId(target.getId());
            task.setToUserId(target.getUserId());
        }
        tasks.save(task);
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordDeferred(OrderEntity source, OrderFollowupCause cause) {
        OrderFollowupTask task = new OrderFollowupTask();
        task.setSourceOrderId(source.getId());
        task.setActivityId(source.getActivityId());
        task.setFromUserId(source.getUserId());
        task.setPlanningPending(true);
        task.setPlanningCause(java.util.Objects.requireNonNull(cause));
        tasks.save(task);
    }
}

