package com.album.last.order.followup;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderFollowupWorkerTest {
    @Mock OrderFollowupTaskRepository tasks;
    @Mock OrderRepository orders;
    @Mock OrderFollowupRedis redis;
    @Mock OrderFollowupMessage messages;
    @Mock ActivityRepository activities;

    @Test
    void releaseWithoutWaiterCompletesTask() {
        OrderFollowupTask task = task();
        task.setMessageDone(true);
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(task));
        when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(new ActivityEntity()));
        new OrderFollowupWorker(tasks, orders, redis, messages, activities).process(1L);
        assertTrue(task.isRedisDone());
        assertTrue(task.isCompleted());
        verify(redis).execute(task);
        verifyNoInteractions(messages);
    }

    @Test
    void redisFailureLeavesTaskPendingForRetry() {
        OrderFollowupTask task = task();
        task.setMessageDone(true);
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(task));
        when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(new ActivityEntity()));
        doThrow(new IllegalStateException("unavailable")).when(redis).execute(task);
        LocalDateTime before = LocalDateTime.now();
        new OrderFollowupWorker(tasks, orders, redis, messages, activities).process(1L);
        assertFalse(task.isCompleted());
        assertFalse(task.isRedisDone());
        assertEquals(1, task.getRetryCount());
        assertTrue(task.getNextRetryAt().isAfter(before));
        assertTrue(task.getLastError().contains("unavailable"));
    }

    private OrderFollowupTask task() {
        OrderFollowupTask task = new OrderFollowupTask();
        task.setSourceOrderId(10L);
        task.setActivityId(2L);
        task.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        return task;
    }

    @Test void missingQualificationRequiresReviewWithoutMarkingRedisOrTaskComplete() {
        OrderFollowupTask task = task();
        task.setMessageDone(true);
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(task));
        when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(new ActivityEntity()));
        doThrow(new com.album.last.order.service.ReconciliationRequiredException("missing source qualification"))
                .when(redis).execute(task);
        new OrderFollowupWorker(tasks, orders, redis, messages, activities).process(1L);
        assertTrue(task.getReviewRequired());
        assertFalse(task.isRedisDone());
        assertFalse(task.isCompleted());
        verifyNoInteractions(messages);
        verify(tasks).save(task);
    }
}
