package com.album.last.album;

import com.album.last.album.service.AlbumService;
import com.album.last.auth.LoginUser;
import com.album.last.album.dto.AlbumCreateRequest;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.merchant.MerchantStatus;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.album.last.activity.ActivityRepository;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AlbumServiceTest {

    @Test void editRechecksTheStateReadUnderTheManagementLock() {
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        var submitted = album(AlbumStatus.PENDING_REVIEW);
        when(albumRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(submitted));
        var error = assertThrows(ResponseStatusException.class,
                () -> albumService.update(loginUser(), 10L, new AlbumCreateRequest()));
        assertEquals(409, error.getStatusCode().value());
        org.mockito.Mockito.verify(albumRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(albumRepository, org.mockito.Mockito.never()).findById(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoInteractions(albumTrackRepository);
    }

    @Mock
    private AlbumRepository albumRepository;

    @Mock
    private MerchantRepository merchantRepository;

    @InjectMocks
    private AlbumService albumService;
    @Mock
    private ActivityRepository activityRepository;
    @Mock
    private AlbumTrackRepository albumTrackRepository;

    @Test
    void draftAlbumCanBeSubmittedForReview() {
        MerchantEntity merchant = activeMerchant();
        AlbumEntity album = album(AlbumStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(merchant));
        when(albumRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(album));
        when(albumRepository.save(album)).thenReturn(album);

        albumService.submitForReview(loginUser(), 10L);

        assertEquals(AlbumStatus.PENDING_REVIEW, album.getStatus());
        assertEquals(null, album.getRejectReason());
    }

    @Test
    void pendingAlbumCanBeApprovedByAdmin() {
        AlbumEntity album = album(AlbumStatus.PENDING_REVIEW);
        when(albumRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(album));
        when(albumRepository.save(album)).thenReturn(album);

        albumService.approve(10L);

        assertEquals(AlbumStatus.APPROVED, album.getStatus());
    }

    @Test
    void draftAlbumCanBeUpdated() {
        MerchantEntity merchant = activeMerchant();
        AlbumEntity album = album(AlbumStatus.DRAFT);
        AlbumCreateRequest request = new AlbumCreateRequest();
        request.setName("修改后的专辑名称");
        request.setArtistName("修改后的歌手");
        request.setDescription("修改后的专辑简介");
        request.setCoverUrl("https://example.com/new-cover.jpg");

        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(merchant));
        when(albumRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(album));
        when(albumRepository.save(album)).thenReturn(album);

        albumService.update(loginUser(), 10L, request);

        assertEquals("修改后的专辑名称", album.getName());
        assertEquals("修改后的歌手", album.getArtistName());
        assertEquals("修改后的专辑简介", album.getDescription());
        assertEquals("https://example.com/new-cover.jpg", album.getCoverUrl());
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

    private AlbumEntity album(AlbumStatus status) {
        AlbumEntity album = new AlbumEntity();
        album.setId(10L);
        album.setMerchantId(100L);
        album.setStatus(status);
        album.setRejectReason("旧的驳回原因");
        return album;
    }
    @Test
    void approvedAlbumWithoutActivitiesCanBeOffShelf() {
        MerchantEntity merchant = activeMerchant();
        AlbumEntity album = album(AlbumStatus.APPROVED);

        when(merchantRepository.findByUserId(1L))
                .thenReturn(Optional.of(merchant));

        when(albumRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(album));

        when(activityRepository.existsByAlbumIdAndStatusNotIn(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(false);

        when(albumRepository.save(album))
                .thenReturn(album);

        when(albumTrackRepository.findByAlbumIdOrderByTrackNoAsc(10L))
                .thenReturn(List.of());

        albumService.offShelf(loginUser(), 10L);

        assertEquals(AlbumStatus.OFF_SHELF, album.getStatus());
    }
    @Test
    void albumWithActivitiesCannotBeOffShelf() {
        MerchantEntity merchant = activeMerchant();
        AlbumEntity album = album(AlbumStatus.APPROVED);

        when(merchantRepository.findByUserId(1L))
                .thenReturn(Optional.of(merchant));

        when(albumRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(album));

        when(activityRepository.existsByAlbumIdAndStatusNotIn(org.mockito.ArgumentMatchers.eq(10L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> albumService.offShelf(loginUser(), 10L)
        );

        assertEquals(
                "该专辑已关联活动，请先处理关联活动",
                exception.getReason()
        );
    }

    @Test void nullTrackIsRejectedBeforeExistingTracksAreDeleted() {
        var request=new AlbumCreateRequest(); request.setName("album"); request.setArtistName("artist");
        request.setDescription("description"); request.setTracks(java.util.Arrays.asList((com.album.last.album.dto.AlbumTrackRequest)null));
        var album=album(AlbumStatus.DRAFT);
        when(merchantRepository.findByUserId(1L)).thenReturn(Optional.of(activeMerchant()));
        when(albumRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(album));
        when(albumRepository.save(album)).thenReturn(album);
        var error=assertThrows(ResponseStatusException.class,()->albumService.update(loginUser(),10L,request));
        assertEquals(400,error.getStatusCode().value());
        org.mockito.Mockito.verify(albumTrackRepository,org.mockito.Mockito.never()).deleteByAlbumId(org.mockito.ArgumentMatchers.any());
        try(var factory=jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            org.junit.jupiter.api.Assertions.assertFalse(factory.getValidator().validate(request).isEmpty());
        }
    }
}
