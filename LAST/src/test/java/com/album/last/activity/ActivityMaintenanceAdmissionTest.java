package com.album.last.activity;

import com.album.last.activity.service.ActivityStockService;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderRepository;
import com.album.last.order.followup.OrderFollowupTaskRepository;
import com.album.last.order.seckill.SeckillRequestRepository;
import com.album.last.order.service.SeckillEligibilityService;
import com.album.last.user.UserRole;
import com.album.last.waitlist.WaitlistEntryRepository;
import com.album.last.waitlist.WaitlistService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ActivityMaintenanceAdmissionTest {
    private final ActivityRepository activities = mock(ActivityRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final SeckillRequestRepository requests = mock(SeckillRequestRepository.class);
    private final WaitlistEntryRepository entries = mock(WaitlistEntryRepository.class);
    private final OrderFollowupTaskRepository tasks = mock(OrderFollowupTaskRepository.class);
    private final ActivityStockService stock = mock(ActivityStockService.class);

    @Test
    void maintenanceBlocksNewSeckill() {
        var a = activity(true);
        when(activities.findById(4L)).thenReturn(Optional.of(a));
        var service = new SeckillEligibilityService(activities, orders, requests, entries, tasks);
        var error = assertThrows(ResponseStatusException.class, () -> service.check(fan(), 4L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("活动维护中，暂时无法抢购，请稍后再试", error.getReason());
        verifyNoInteractions(orders, requests, entries, tasks);
    }

    @Test
    void maintenanceBlocksJoiningBeforeStockRead() {
        when(activities.findByIdForUpdate(4L)).thenReturn(Optional.of(activity(true)));
        var service = new WaitlistService(entries, activities, stock, orders, tasks,
                mock(com.album.last.order.seckill.SeckillRequestRepository.class));
        var error = assertThrows(ResponseStatusException.class, () -> service.join(fan(), 4L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals("活动维护中，暂时无法加入候补，请稍后再试", error.getReason());
        verifyNoInteractions(entries, stock, orders, tasks);
    }

    @Test
    void disablingMaintenanceUsesNormalEligibilityChecks() {
        var a = activity(false);
        when(activities.findById(4L)).thenReturn(Optional.of(a));
        var service = new SeckillEligibilityService(activities, orders, requests, entries, tasks);
        assertSame(a, service.check(fan(), 4L));
    }

    @Test
    void disablingMaintenanceDoesNotAllowEndedActivity() {
        var a = activity(false);
        a.setSaleEndTime(LocalDateTime.now().minusMinutes(1));
        when(activities.findById(4L)).thenReturn(Optional.of(a));
        var service = new SeckillEligibilityService(activities, orders, requests, entries, tasks);
        var error = assertThrows(ResponseStatusException.class, () -> service.check(fan(), 4L));
        assertEquals("抢购已结束", error.getReason());
    }

    private LoginUser fan() { return new LoginUser(12L, "fan", UserRole.FAN); }
    private ActivityEntity activity(boolean maintenance) {
        var a = new ActivityEntity();
        a.setId(4L); a.setStatus(ActivityStatus.PUBLISHED); a.setMaintenanceEnabled(maintenance);
        a.setSaleStartTime(LocalDateTime.now().minusDays(1));
        a.setSaleEndTime(LocalDateTime.now().plusDays(1));
        return a;
    }
}
