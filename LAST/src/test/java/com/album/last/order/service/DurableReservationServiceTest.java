package com.album.last.order.service;
import com.album.last.order.seckill.*;
import com.album.last.activity.*;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class DurableReservationServiceTest {
    @Test void buyersUseReservationReadLockAndNeverExclusiveActivityLock() {
        var rows=mock(SeckillRequestRepository.class);var redis=mock(SeckillRedisService.class);var activities=mock(ActivityRepository.class);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request()));
        var a=new ActivityEntity();a.setStatus(ActivityStatus.PUBLISHED);
        a.setSaleStartTime(java.time.LocalDateTime.now().minusHours(1));a.setSaleEndTime(java.time.LocalDateTime.now().plusHours(1));
        when(activities.findByIdForReservation(1L)).thenReturn(Optional.of(a));
        when(redis.trySeckill("r1",1L,2L)).thenReturn(SeckillRedisResult.SUCCESS);
        assertEquals(SeckillRedisResult.SUCCESS,new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verify(activities,never()).findByIdForUpdate(any());
    }
    @Test void lockedAdministrativeWriterFailsBeforeAnyRedisCall() {
        var rows=mock(SeckillRequestRepository.class);var redis=mock(SeckillRedisService.class);var activities=mock(ActivityRepository.class);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request()));
        when(activities.findByIdForReservation(1L)).thenThrow(new org.springframework.dao.CannotAcquireLockException("NOWAIT"));
        assertThrows(ReservationNotAttemptedException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis);
    }
    @Test void endedActivityCannotReserveAfterWaitingForLock() {
        var rows=mock(SeckillRequestRepository.class); var redis=mock(SeckillRedisService.class); var activities=mock(ActivityRepository.class);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request()));
        var a=new ActivityEntity();a.setStatus(ActivityStatus.FINISHED);
        a.setSaleStartTime(java.time.LocalDateTime.now().minusHours(1));a.setSaleEndTime(java.time.LocalDateTime.now().minusSeconds(1));
        when(activities.findByIdForReservation(1L)).thenReturn(Optional.of(a));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis);
    }
    @Test void publishedButExpiredActivityCannotReserve() {
        var rows=mock(SeckillRequestRepository.class); var redis=mock(SeckillRedisService.class); var activities=mock(ActivityRepository.class);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request()));
        var a=new ActivityEntity();a.setStatus(ActivityStatus.PUBLISHED);
        a.setSaleStartTime(java.time.LocalDateTime.now().minusHours(1));a.setSaleEndTime(java.time.LocalDateTime.now().minusSeconds(1));
        when(activities.findByIdForReservation(1L)).thenReturn(Optional.of(a));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis);
    }
    @Test void terminalRequestCannotReserveAgainAfterMarkerExpiry() {
        var rows=mock(SeckillRequestRepository.class); var redis=mock(SeckillRedisService.class); var activities=mock(ActivityRepository.class);
        var r=request(); r.setStatus(SeckillRequestStatus.FAILED);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(r));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis,activities);
    }
    @Test void reviewedProcessingRequestCannotReserve() {
        var rows=mock(SeckillRequestRepository.class); var redis=mock(SeckillRedisService.class); var activities=mock(ActivityRepository.class);
        var r=request(); r.setReviewRequired(true);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(r));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis);
    }
    @Test void maintenanceStopsRequestThatPassedEarlierEligibilityCheck() {
        var rows=mock(SeckillRequestRepository.class); var redis=mock(SeckillRedisService.class); var activities=mock(ActivityRepository.class);
        when(rows.findByRequestIdForUpdate("r1")).thenReturn(Optional.of(request()));
        var a=new ActivityEntity(); a.setMaintenanceEnabled(true);
        when(activities.findByIdForReservation(1L)).thenReturn(Optional.of(a));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new DurableReservationService(rows,redis,activities).trySeckill("r1",1L,2L));
        verifyNoInteractions(redis);
    }
    private SeckillRequestEntity request() {
        var r=new SeckillRequestEntity(); r.setRequestId("r1");r.setActivityId(1L);r.setUserId(2L);
        r.setStatus(SeckillRequestStatus.PROCESSING);r.setReservationTracked(true);return r;
    }
}
