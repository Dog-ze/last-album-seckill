package com.album.last.activity;

import com.album.last.activity.dto.ActivityPublishRequest;
import com.album.last.activity.dto.ActivitySaveRequest;
import com.album.last.activity.service.ActivityService;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.album.*;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.*;
import com.album.last.user.UserRole;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class ActivityPublicationTest {
    final ActivityRepository activities = mock(ActivityRepository.class);
    final AlbumRepository albums = mock(AlbumRepository.class);
    final MerchantRepository merchants = mock(MerchantRepository.class);
    final ActivityStockService stock = mock(ActivityStockService.class);
    final ActivityService service = new ActivityService(activities, albums, merchants, stock);
    final LoginUser user = new LoginUser(1L, "merchant", UserRole.MERCHANT);

    ActivityEntity prepare(ActivityStatus status) {
        var merchant = new MerchantEntity();
        merchant.setId(100L); merchant.setStatus(MerchantStatus.ACTIVE);
        when(merchants.findByUserId(1L)).thenReturn(Optional.of(merchant));
        var activity = new ActivityEntity();
        activity.setId(20L); activity.setMerchantId(100L); activity.setAlbumId(10L);
        activity.setTotalStock(10); activity.setStatus(status);
        when(activities.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));
        return activity;
    }

    ActivityPublishRequest schedule() {
        var request = new ActivityPublishRequest();
        request.setSaleStartTime(LocalDateTime.now().plusDays(1));
        request.setSaleEndTime(LocalDateTime.now().plusDays(2));
        return request;
    }

    @Test void expiredLegacyScheduleCanBeReplacedWhenPublishing() {
        var activity = prepare(ActivityStatus.APPROVED);
        activity.setSaleStartTime(LocalDateTime.now().minusDays(2));
        activity.setSaleEndTime(LocalDateTime.now().minusDays(1));
        var album = new AlbumEntity(); album.setMerchantId(100L); album.setStatus(AlbumStatus.APPROVED);
        when(albums.findById(10L)).thenReturn(Optional.of(album));
        when(activities.save(activity)).thenReturn(activity);
        var request = schedule();
        service.publish(user, 20L, request);
        assertEquals(ActivityStatus.PUBLISHED, activity.getStatus());
        assertEquals(request.getSaleStartTime(), activity.getSaleStartTime());
        assertEquals(request.getSaleEndTime(), activity.getSaleEndTime());
        assertNotNull(activity.getPublishedAt());
        verify(stock).initializeStock(20L, 10);
        assertThrows(ResponseStatusException.class, () -> service.publish(user, 20L, request));
        verify(stock, times(1)).initializeStock(20L, 10);
    }

    @Test void invalidSchedulesKeepApprovalAndDoNotInitializeStock() {
        var activity = prepare(ActivityStatus.APPROVED);
        var request = schedule();
        request.setSaleStartTime(LocalDateTime.now().minusMinutes(1));
        assertEquals("开售时间必须晚于当前时间", assertThrows(ResponseStatusException.class,
                () -> service.publish(user, 20L, request)).getReason());
        request.setSaleStartTime(LocalDateTime.now().plusDays(1));
        request.setSaleEndTime(request.getSaleStartTime());
        assertEquals("结束时间必须晚于开售时间", assertThrows(ResponseStatusException.class,
                () -> service.publish(user, 20L, request)).getReason());
        assertThrows(ResponseStatusException.class, () -> service.publish(user, 20L, new ActivityPublishRequest()));
        assertEquals(ActivityStatus.APPROVED, activity.getStatus());
        assertNull(activity.getPublishedAt());
        verify(activities, never()).save(any());
        verifyNoInteractions(stock);
    }

    @Test void otherMerchantCannotPublishActivity() {
        var activity = prepare(ActivityStatus.APPROVED);
        activity.setMerchantId(999L);
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> service.publish(user, 20L, schedule())).getStatusCode().value());
        verifyNoInteractions(stock);
    }

    @Test void activityWhoseAlbumIsNoLongerApprovedCannotPublish() {
        var activity = prepare(ActivityStatus.APPROVED);
        var album = new AlbumEntity(); album.setMerchantId(100L); album.setStatus(AlbumStatus.OFF_SHELF);
        when(albums.findById(10L)).thenReturn(Optional.of(album));
        assertThrows(ResponseStatusException.class, () -> service.publish(user, 20L, schedule()));
        assertEquals(ActivityStatus.APPROVED, activity.getStatus());
        verifyNoInteractions(stock);
    }

    @Test void draftPayloadNeedsNoScheduleButPublicationDoes() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var draft = new ActivitySaveRequest();
            draft.setAlbumId(10L); draft.setName("活动"); draft.setPrice(new BigDecimal("188.00"));
            draft.setTotalStock(10); draft.setPurchaseLimit(1); draft.setPaymentTimeoutMinutes(15);
            assertTrue(validator.validate(draft).isEmpty());
            assertEquals(2, validator.validate(new ActivityPublishRequest()).size());
            assertTrue(validator.validate(schedule()).isEmpty());
        }
    }
}
