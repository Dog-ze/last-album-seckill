package com.album.last.order.service;
import com.album.last.order.seckill.*;
import com.album.last.order.followup.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class RecoveryBehaviorTest {
    @Test void permanentConflictPreservesQualificationAndRequiresReview() {
        var repository = mock(SeckillRequestRepository.class);
        var request = new SeckillRequestEntity(); request.setStatus(SeckillRequestStatus.COMPENSATING);
        when(repository.findByRequestIdForUpdate("r")).thenReturn(Optional.of(request));
        new RequestRecoveryService(repository).failed("r", new ReconciliationRequiredException("owner mismatch"));
        assertEquals(SeckillRequestStatus.COMPENSATING, request.getStatus());
        assertTrue(request.getReviewRequired()); assertTrue(request.recoveryPaused());
        assertTrue(request.getRecoveryError().contains("owner mismatch"));
    }
    @Test void transientFailureBacksOffThenEscalatesWithoutDeclaringSuccess() {
        var repository = mock(SeckillRequestRepository.class);
        var request = new SeckillRequestEntity(); request.setStatus(SeckillRequestStatus.COMPENSATING);
        when(repository.findByRequestIdForUpdate("r")).thenReturn(Optional.of(request));
        var service = new RequestRecoveryService(repository);
        service.failed("r", new IllegalStateException("offline"));
        assertFalse(request.getReviewRequired()); assertTrue(request.getRecoveryAfter().isAfter(LocalDateTime.now()));
        for (int i=1; i<10; i++) service.failed("r", new IllegalStateException("offline"));
        assertTrue(request.getReviewRequired()); assertEquals(10, request.getRecoveryAttempts());
        assertFalse(request.isTerminal());
    }
    @Test void lateErrorCannotChangeSuccessfulRequest() {
        var repository = mock(SeckillRequestRepository.class);
        var request = new SeckillRequestEntity(); request.setStatus(SeckillRequestStatus.SUCCESS);
        when(repository.findByRequestIdForUpdate("r")).thenReturn(Optional.of(request));
        new RequestRecoveryService(repository).failed("r", new IllegalStateException("late"));
        assertNull(request.getReviewRequired()); assertNull(request.getRecoveryAttempts());
    }
    @Test void reviewTaskIsNotExecutedAndKeepsRedisProgress() {
        var tasks = mock(OrderFollowupTaskRepository.class);
        var task = new OrderFollowupTask(); task.setReviewRequired(true); task.setRedisDone(true);
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(task));
        var redis = mock(OrderFollowupRedis.class); var messages = mock(OrderFollowupMessage.class);
        new OrderFollowupWorker(tasks, mock(com.album.last.order.OrderRepository.class), redis, messages, mock(com.album.last.activity.ActivityRepository.class)).process(1L);
        verifyNoInteractions(redis, messages); assertTrue(task.isRedisDone()); assertFalse(task.isCompleted());
    }
    @Test void predecessorBlocksLaterHandoff() {
        var tasks=mock(OrderFollowupTaskRepository.class); var task=new OrderFollowupTask();
        task.setSourceOrderId(11L); task.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        when(tasks.findByIdForUpdate(1L)).thenReturn(Optional.of(task));
        when(tasks.existsByTargetOrderIdAndRedisDoneFalse(11L)).thenReturn(true);
        var redis=mock(OrderFollowupRedis.class);
        new OrderFollowupWorker(tasks,mock(com.album.last.order.OrderRepository.class),redis,mock(OrderFollowupMessage.class),mock(com.album.last.activity.ActivityRepository.class)).process(1L);
        verifyNoInteractions(redis); assertFalse(task.isCompleted());
    }
}
