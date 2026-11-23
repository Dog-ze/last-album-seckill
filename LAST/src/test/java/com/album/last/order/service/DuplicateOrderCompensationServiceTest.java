package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.order.OrderRepository;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.*;
import com.album.last.order.seckill.message.SeckillMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class DuplicateOrderCompensationServiceTest {
    @Mock SeckillRequestRepository requests;
    @Mock ActivityRepository activities;
    @Mock OrderRepository orders;
    @Mock OrderFollowupTaskRepository followupTasks;
    @Mock SeckillRedisService redis;
    @InjectMocks DuplicateOrderCompensationService service;
    private final SeckillMessage message = new SeckillMessage("request-1", 10L, 1L);

    private SeckillRequestEntity prepare() {
        var request = new SeckillRequestEntity();
        request.setRequestId("request-1"); request.setActivityId(10L); request.setUserId(1L);
        request.setStatus(SeckillRequestStatus.PROCESSING);
        when(requests.findByRequestIdForUpdate("request-1")).thenReturn(Optional.of(request));
        return request;
    }

    @Test void rejectionIsPersistedBeforeRedisIsTouched() {
        var request = prepare();
        assertTrue(service.reject(message));
        assertEquals(SeckillRequestStatus.COMPENSATING, request.getStatus());
        assertEquals(DuplicateActiveOrderException.FAILURE_REASON, request.getFailureReason());
        verify(requests).saveAndFlush(request);
        verifyNoInteractions(redis);
        assertTrue(service.reject(message));
        verify(requests, times(1)).saveAndFlush(request);
    }

    @Test void activeOriginalOrderKeepsItsQualification() {
        prepare(); service.reject(message);
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(new ActivityEntity()));
        when(orders.existsByActivityIdAndUserIdAndStatusIn(eq(10L), eq(1L), any())).thenReturn(true);
        service.compensate(message);
        verify(redis).rollbackDuplicateRequest("request-1", 10L, 1L, true);
    }

    @Test void closedOriginalOrderReleasesQualification() {
        prepare(); service.reject(message);
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(new ActivityEntity()));
        service.compensate(message);
        verify(redis).rollbackDuplicateRequest("request-1", 10L, 1L, false);
    }

    @Test void unfinishedFollowupStillNeedsOriginalQualification() {
        prepare(); service.reject(message);
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(new ActivityEntity()));
        when(followupTasks.existsPendingQualification(10L, 1L)).thenReturn(true);
        service.compensate(message);
        verify(redis).rollbackDuplicateRequest("request-1", 10L, 1L, true);
    }

    @Test void successfulRequestCannotBeRejectedOrCompensated() {
        prepare().setStatus(SeckillRequestStatus.SUCCESS);
        assertFalse(service.reject(message));
        service.compensate(message);
        verifyNoInteractions(redis, activities);
    }

    @Test void processingRequestCannotBeCompensatedBeforeRejectionIsSaved() {
        prepare(); service.compensate(message);
        verifyNoInteractions(redis, activities);
    }

    @Test void mismatchingMessageCannotRejectAnotherUsersReservation() {
        prepare();
        assertThrows(IllegalStateException.class,
                () -> service.reject(new SeckillMessage("request-1", 10L, 2L)));
        verify(requests, never()).saveAndFlush(any());
        verifyNoInteractions(redis);
    }

    @Test void completedMarkerSkipsCurrentQualificationChecks() {
        prepare(); service.reject(message);
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(new ActivityEntity()));
        when(redis.isRequestRollbackDone("request-1",10L,1L,true)).thenReturn(true);
        service.compensate(message);
        verifyNoInteractions(orders,followupTasks);
        verify(redis,never()).rollbackDuplicateRequest(any(),any(),any(),anyBoolean());
    }
    @Test void maintenanceAllowsLockedDuplicateRecovery() {
        prepare(); service.reject(message);
        var activity = new ActivityEntity(); activity.setMaintenanceEnabled(true);
        when(activities.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        service.compensate(message);
        verify(redis).rollbackDuplicateRequest(eq("request-1"), eq(10L), eq(1L), anyBoolean());
    }
}
