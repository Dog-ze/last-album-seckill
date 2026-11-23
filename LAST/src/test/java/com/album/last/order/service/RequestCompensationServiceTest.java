package com.album.last.order.service;

import com.album.last.activity.*;
import com.album.last.order.OrderRepository;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class RequestCompensationServiceTest {
    final SeckillRequestRepository requests = mock(SeckillRequestRepository.class);
    final ActivityRepository activities = mock(ActivityRepository.class);
    final OrderRepository orders = mock(OrderRepository.class);
    final OrderFollowupTaskRepository tasks = mock(OrderFollowupTaskRepository.class);
    final SeckillRedisService redis = mock(SeckillRedisService.class);
    final RequestCompensationService service = new RequestCompensationService(requests, activities, orders, tasks, redis);
    final SeckillMessage message = new SeckillMessage("r1", 10L, 1L);
    SeckillRequestEntity request;
    ActivityEntity activity;
    @BeforeEach void setup() {
        request = new SeckillRequestEntity(); request.setRequestId("r1"); request.setActivityId(10L);
        request.setUserId(1L); request.setStatus(SeckillRequestStatus.PROCESSING);
        request.setUpdatedAt(LocalDateTime.now().minusMinutes(5));
        activity = new ActivityEntity();
        when(requests.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request));
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
    }
    @Test void beginOnlyPersistsCancellation() {
        assertEquals(SeckillCompensationType.NORMAL, service.begin("r1", message, "failed", null, false).type());
        assertEquals(SeckillRequestStatus.COMPENSATING, request.getStatus());
        verifyNoInteractions(redis);
        verify(requests).saveAndFlush(request);
    }
    @Test void successfulRequestCannotBeCancelled() {
        request.setStatus(SeckillRequestStatus.SUCCESS);
        assertNull(service.begin("r1", message, "failed", null, false));
        verifyNoInteractions(redis, orders, tasks);
    }
    @Test void identityIsCheckedEvenForTerminalRequests() {
        request.setStatus(SeckillRequestStatus.SUCCESS);
        assertThrows(IllegalStateException.class, () -> service.begin("r1", new SeckillMessage("r1", 10L, 2L), "x", null, false));
    }
    @Test void activeOrderSelectsDuplicateWithoutReturningStockYet() {
        when(orders.existsByActivityIdAndUserIdAndStatusIn(eq(10L), eq(1L), any())).thenReturn(true);
        assertEquals(SeckillCompensationType.DUPLICATE, service.begin("r1", message, "send", null, false).type());
        verifyNoInteractions(redis);
    }
    @Test void recentRequestIsRecheckedInsideLock() {
        assertNull(service.begin("r1", null, "timeout", LocalDateTime.now().minusMinutes(10), false));
        assertEquals(SeckillRequestStatus.PROCESSING, request.getStatus());
    }
    @Test void unknownLegacyTypeCannotRefund() {
        request.setStatus(SeckillRequestStatus.COMPENSATING);
        assertThrows(IllegalStateException.class, () -> service.begin("r1", message, "overwrite", null, false));
        verifyNoInteractions(redis);
    }
    @Test void legacyDuplicatePreservesReasonAndBackfillsType() {
        request.setStatus(SeckillRequestStatus.COMPENSATING);
        request.setFailureReason(DuplicateActiveOrderException.FAILURE_REASON);
        assertEquals(SeckillCompensationType.DUPLICATE, service.begin("r1", message, "overwrite", null, false).type());
        assertEquals(DuplicateActiveOrderException.FAILURE_REASON, request.getFailureReason());
    }
    @Test void completedRedisSkipsQualificationReevaluation() {
        normal();
        when(redis.isRequestRollbackDone("r1", 10L, 1L, false)).thenReturn(true);
        service.complete(message);
        assertEquals(SeckillRequestStatus.FAILED, request.getStatus());
        verify(redis, never()).rollbackRequest(any(), any(), any());
        verifyNoInteractions(orders, tasks);
    }
    @Test void redisFailureKeepsCompensating() {
        normal(); doThrow(new IllegalStateException("redis down")).when(redis).rollbackRequest("r1", 10L, 1L);
        assertThrows(IllegalStateException.class, () -> service.complete(message));
        assertEquals(SeckillRequestStatus.COMPENSATING, request.getStatus());
        verify(requests, never()).saveAndFlush(any());
    }
    @Test void maintenanceAllowsLockedRecovery() {
        normal(); activity.setMaintenanceEnabled(true);
        service.complete(message);
        assertEquals(SeckillRequestStatus.FAILED, request.getStatus());
        verify(redis).rollbackRequest("r1", 10L, 1L);
    }
    @Test void changedQualificationDoesNotSwitchTypeOrRefund() {
        normal(); when(tasks.existsPendingQualification(10L, 1L)).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> service.complete(message));
        verify(redis, never()).rollbackRequest(any(), any(), any());
        assertEquals(SeckillCompensationType.NORMAL, request.getCompensationType());
    }
    @Test void linkedOrderBlocksCancellation() {
        request.setOrderId(90L);
        assertThrows(IllegalStateException.class, () -> service.begin("r1", message, "failed", null, false));
        verifyNoInteractions(redis);
    }
    private void normal() { request.setStatus(SeckillRequestStatus.COMPENSATING); request.setCompensationType(SeckillCompensationType.NORMAL); }
}
