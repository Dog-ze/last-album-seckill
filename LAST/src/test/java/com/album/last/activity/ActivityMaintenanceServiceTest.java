package com.album.last.activity;

import com.album.last.activity.service.ActivityMaintenanceService;
import com.album.last.auth.LoginUser;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ActivityMaintenanceServiceTest {
    @Mock ActivityRepository activityRepository;
    @InjectMocks ActivityMaintenanceService maintenanceService;

    @Test
    void enablePreservesActivityRulesAndStock() {
        var activity = activity();
        when(activityRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(activity));
        when(activityRepository.save(activity)).thenReturn(activity);
        var response = maintenanceService.update(admin(), 4L, true, "  检查库存异常  ");
        assertTrue(response.maintenanceEnabled());
        assertEquals("检查库存异常", response.maintenanceReason());
        assertEquals(1L, response.maintenanceUpdatedBy());
        assertNotNull(response.maintenanceUpdatedAt());
        assertEquals(ActivityStatus.PUBLISHED, activity.getStatus());
        assertEquals(20, activity.getTotalStock());
        assertEquals(20, activity.getAvailableStock());
        assertEquals(LocalDateTime.of(2026, 11, 1, 10, 0), activity.getSaleStartTime());
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 0), activity.getSaleEndTime());
    }

    @Test
    void disableClearsReasonWithoutRepublishing() {
        var activity = activity();
        activity.setMaintenanceEnabled(true);
        activity.setMaintenanceReason("检查库存");
        when(activityRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(activity));
        when(activityRepository.save(activity)).thenReturn(activity);
        var response = maintenanceService.update(admin(), 4L, false, null);
        assertFalse(response.maintenanceEnabled());
        assertNull(response.maintenanceReason());
        assertEquals(ActivityStatus.PUBLISHED, activity.getStatus());
        assertEquals(20, activity.getTotalStock());
    }

    @Test
    void enableRequiresReason() {
        var error = assertThrows(ResponseStatusException.class,
                () -> maintenanceService.update(admin(), 4L, true, "   "));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(activityRepository, never()).save(any());
    }

    @Test
    void reasonCannotExceed500Characters() {
        var error = assertThrows(ResponseStatusException.class,
                () -> maintenanceService.update(admin(), 4L, true, "测".repeat(501)));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(activityRepository);
    }

    @Test
    void nonAdminCannotChangeMaintenance() {
        var error = assertThrows(ResponseStatusException.class,
                () -> maintenanceService.update(new LoginUser(12L, "fan", UserRole.FAN), 4L, true, "检查"));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verifyNoInteractions(activityRepository);
    }

    @Test
    void missingActivityReturns404() {
        when(activityRepository.findByIdForUpdate(4L)).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class,
                () -> maintenanceService.update(admin(), 4L, true, "检查"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    @Test
    void getReturnsStateWithoutSaving() {
        var activity = activity();
        activity.setMaintenanceEnabled(true);
        activity.setMaintenanceReason("检查库存");
        when(activityRepository.findById(4L)).thenReturn(Optional.of(activity));
        var response = maintenanceService.get(admin(), 4L);
        assertTrue(response.maintenanceEnabled());
        assertEquals("检查库存", response.maintenanceReason());
        verify(activityRepository, never()).save(any());
    }

    @Test
    void invalidIdIsRejected() {
        assertThrows(ResponseStatusException.class, () -> maintenanceService.get(admin(), 0L));
        verifyNoInteractions(activityRepository);
    }

    private LoginUser admin() { return new LoginUser(1L, "admin", UserRole.ADMIN); }
    private ActivityEntity activity() {
        var a = new ActivityEntity();
        a.setId(4L); a.setName("测试活动"); a.setStatus(ActivityStatus.PUBLISHED);
        a.setTotalStock(20); a.setAvailableStock(20);
        a.setSaleStartTime(LocalDateTime.of(2026, 11, 1, 10, 0));
        a.setSaleEndTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        return a;
    }
}
