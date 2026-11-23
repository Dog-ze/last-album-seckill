package com.album.last.activity;

import com.album.last.activity.dto.ActivitySaveRequest;
import com.album.last.activity.dto.ActivityPublishRequest;
import com.album.last.activity.service.ActivityService;
import com.album.last.activity.service.ActivityStockService;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.album.AlbumStatus;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ActivityServiceTest {

    @Test void editRechecksTheStateReadUnderTheManagementLock() {
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        var submitted = activity(ActivityStatus.PENDING_REVIEW);
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(submitted));
        var error = assertThrows(ResponseStatusException.class,
                () -> activityService.update(loginUser(), 20L, validRequest()));
        assertEquals(409, error.getStatusCode().value());
        verify(activityRepository, org.mockito.Mockito.never()).save(any());
        verify(activityRepository, org.mockito.Mockito.never()).findById(any());
    }

    @Test
    void draftCanBeCreatedWithoutSchedule() {
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(approvedAlbum()));
        when(activityRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var request = validRequest();
        var response = activityService.create(loginUser(), request);
        assertEquals(null, response.getSaleStartTime());
        assertEquals(null, response.getSaleEndTime());
    }

    @Test
    void editingDraftRemovesLegacySchedule() {
        var activity = activity(ActivityStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(approvedAlbum()));
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));
        when(activityRepository.save(activity)).thenReturn(activity);
        var response = activityService.update(loginUser(), 20L, validRequest());
        assertEquals(ActivityStatus.DRAFT, response.getStatus());
        assertEquals(null, response.getSaleStartTime());
        assertEquals(null, response.getSaleEndTime());
    }

    @Test
    void purchaseLimitGreaterThanOneCannotCreateActivity() {
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        var request = validRequest();
        request.setPurchaseLimit(3);
        var error = assertThrows(ResponseStatusException.class,
                () -> activityService.create(loginUser(), request));
        assertEquals("每人限购数量固定为1", error.getReason());
        verify(activityRepository, org.mockito.Mockito.never()).save(any());
    }

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private AlbumRepository albumRepository;

    @Mock
    private MerchantRepository merchantRepository;

    @Mock
    private ActivityStockService activityStockService;

    @InjectMocks
    private ActivityService activityService;

    @Test
    void approvedAlbumCanCreateDraftActivity() {
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(approvedAlbum()));
        when(activityRepository.save(any(ActivityEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var response = activityService.create(loginUser(), validRequest());

        assertEquals(ActivityStatus.DRAFT, response.getStatus());
        assertEquals(10, response.getAvailableStock());
    }

    @Test
    void activityPaymentTimeoutIsAlwaysFifteenMinutes() {
        ActivitySaveRequest request = validRequest();
        request.setPaymentTimeoutMinutes(60);

        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(approvedAlbum()));
        when(activityRepository.save(any(ActivityEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var response = activityService.create(loginUser(), request);

        assertEquals(15, response.getPaymentTimeoutMinutes());
    }

    @Test
    void unapprovedAlbumCannotCreateActivity() {
        AlbumEntity album = approvedAlbum();
        album.setStatus(AlbumStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(album));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> activityService.create(loginUser(), validRequest())
        );

        assertEquals("只有审核通过的专辑才能创建活动", exception.getReason());
    }

    @Test
    void draftActivityCanBeSubmittedForReview() {
        ActivityEntity activity = activity(ActivityStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));
        when(activityRepository.save(activity)).thenReturn(activity);

        activityService.submitForReview(loginUser(), 20L);

        assertEquals(ActivityStatus.PENDING_REVIEW, activity.getStatus());
        assertEquals(null, activity.getRejectReason());
    }

    @Test
    void pendingActivityCanBeApprovedByAdmin() {
        ActivityEntity activity = activity(ActivityStatus.PENDING_REVIEW);
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));
        when(activityRepository.save(activity)).thenReturn(activity);

        activityService.approve(20L);

        assertEquals(ActivityStatus.APPROVED, activity.getStatus());
    }

    @Test
    void approvedFutureActivityCanBePublishedAndInitializesRedisStock() {
        ActivityEntity activity = activity(ActivityStatus.APPROVED);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(approvedAlbum()));
        when(activityRepository.save(activity)).thenReturn(activity);

        activityService.publish(loginUser(), 20L, publishRequest());

        assertEquals(ActivityStatus.PUBLISHED, activity.getStatus());
        verify(activityStockService).initializeStock(20L, 10);
    }

    @Test
    void draftActivityCannotBePublished() {
        ActivityEntity activity = activity(ActivityStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(activityRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(activity));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> activityService.publish(loginUser(), 20L, publishRequest())
        );

        assertEquals("只有审核通过的活动才能发布", exception.getReason());
    }

    private LoginUser loginUser() {
        return new LoginUser(1L, "merchant01", UserRole.MERCHANT);
    }

    private MerchantEntity activeMerchant() {
        MerchantEntity merchant = new MerchantEntity();
        merchant.setId(100L);
        merchant.setUserId(1L);
        merchant.setStatus(MerchantStatus.ACTIVE);
        return merchant;
    }

    private AlbumEntity approvedAlbum() {
        AlbumEntity album = new AlbumEntity();
        album.setId(10L);
        album.setMerchantId(100L);
        album.setStatus(AlbumStatus.APPROVED);
        return album;
    }

    private ActivitySaveRequest validRequest() {
        ActivitySaveRequest request = new ActivitySaveRequest();
        request.setAlbumId(10L);
        request.setName("首发抢购活动");
        request.setPrice(new BigDecimal("99.00"));
        request.setTotalStock(10);
        request.setPurchaseLimit(1);
        request.setPaymentTimeoutMinutes(15);
        return request;
    }

    private ActivityPublishRequest publishRequest() {
        var request = new ActivityPublishRequest();
        request.setSaleStartTime(LocalDateTime.now().plusDays(1));
        request.setSaleEndTime(LocalDateTime.now().plusDays(2));
        return request;
    }

    private ActivityEntity activity(ActivityStatus status) {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(20L);
        activity.setMerchantId(100L);
        activity.setAlbumId(10L);
        activity.setName("首发抢购活动");
        activity.setPrice(new BigDecimal("99.00"));
        activity.setTotalStock(10);
        activity.setAvailableStock(10);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(15);
        activity.setSaleStartTime(LocalDateTime.now().plusDays(1));
        activity.setSaleEndTime(LocalDateTime.now().plusDays(2));
        activity.setStatus(status);
        activity.setRejectReason("旧的驳回原因");
        return activity;
    }
}
