package com.album.last.activity;

import com.album.last.activity.service.ActivityService;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.album.AlbumRepository;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ActivityInventoryDisplayTest {
    @Mock ActivityRepository activityRepository;
    @Mock AlbumRepository albumRepository;
    @Mock MerchantRepository merchantRepository;
    @Mock ActivityStockService activityStockService;
    @InjectMocks ActivityService activityService;

    private final LoginUser loginUser = new LoginUser(1L, "merchant", UserRole.MERCHANT);

    @BeforeEach
    void setUp() {
        MerchantEntity merchant = new MerchantEntity();
        merchant.setId(100L);
        merchant.setStatus(MerchantStatus.ACTIVE);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(merchant));
    }

    @Test
    void draftShowsConfiguredStockWithoutRedis() {
        ActivityEntity activity = activity(10L, ActivityStatus.DRAFT);
        activity.setAvailableStock(3);
        listContains(activity);
        assertEquals(10, activityService.listMyActivities(loginUser).get(0).getAvailableStock());
        verifyNoInteractions(activityStockService);
    }

    @Test
    void publishedShowsRedisStockInsteadOfDatabaseInitialValue() {
        listContains(activity(10L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L)).thenReturn(7);
        assertEquals(7, activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    @Test
    void soldOutRemainsZero() {
        listContains(activity(10L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L)).thenReturn(0);
        assertEquals(0, activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    @Test
    void finishedActivityStillReadsRedis() {
        listContains(activity(10L, ActivityStatus.FINISHED));
        when(activityStockService.getAvailableStock(10L)).thenReturn(2);
        assertEquals(2, activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    @Test
    void connectionFailureDoesNotInventStockOrHideOtherActivities() {
        listContains(activity(10L, ActivityStatus.PUBLISHED), activity(11L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L))
                .thenThrow(new RedisConnectionFailureException("unavailable"));
        when(activityStockService.getAvailableStock(11L)).thenReturn(6);
        var result = activityService.listMyActivities(loginUser);
        assertEquals(2, result.size());
        assertNull(result.get(0).getAvailableStock());
        assertEquals(10, result.get(0).getTotalStock());
        assertEquals(6, result.get(1).getAvailableStock());
    }

    @Test
    void missingStockIsUnavailable() {
        listContains(activity(10L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "库存未初始化"));
        assertNull(activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    @Test
    void negativeStockIsUnavailable() {
        listContains(activity(10L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L)).thenReturn(-1);
        assertNull(activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    @Test
    void stockAboveTotalIsUnavailable() {
        listContains(activity(10L, ActivityStatus.PUBLISHED));
        when(activityStockService.getAvailableStock(10L)).thenReturn(11);
        assertNull(activityService.listMyActivities(loginUser).get(0).getAvailableStock());
    }

    private void listContains(ActivityEntity... activities) {
        when(activityRepository.findByMerchantIdOrderByCreatedAtDesc(100L)).thenReturn(List.of(activities));
    }

    private ActivityEntity activity(Long id, ActivityStatus status) {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(id);
        activity.setMerchantId(100L);
        activity.setTotalStock(10);
        activity.setAvailableStock(10);
        activity.setStatus(status);
        if (status == ActivityStatus.PUBLISHED || status == ActivityStatus.FINISHED) {
            activity.setPublishedAt(LocalDateTime.of(2026, 11, 1, 10, 0));
        }
        return activity;
    }
}
