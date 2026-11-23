package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.album.AlbumTrackRepository;
import com.album.last.activity.vo.FanActivityDetailResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FanActivityServiceTest {

    @Mock
    private ActivityRepository activityRepository;

    @Mock
    private AlbumRepository albumRepository;

    @Mock
    private AlbumTrackRepository albumTrackRepository;

    @Mock
    private ActivityStockService activityStockService;

    @InjectMocks
    private FanActivityService fanActivityService;

    @Test
    void currentActivityUsesOnlyPublishedActivitiesWhoseEndTimeIsInTheFuture() {
        ActivityEntity activity = activeActivity();
        AlbumEntity album = album();
        when(activityRepository.findFirstByStatusAndSaleEndTimeAfterOrderByPublishedAtDesc(
                eq(ActivityStatus.PUBLISHED),
                any(LocalDateTime.class)
        )).thenReturn(Optional.of(activity));
        when(albumRepository.findById(10L)).thenReturn(Optional.of(album));
        when(albumTrackRepository.findByAlbumIdOrderByTrackNoAsc(10L)).thenReturn(List.of());

        FanActivityDetailResponse response = fanActivityService.getCurrentActivity();

        assertEquals(20L, response.getId());
        assertEquals("限量专辑活动", response.getActivityName());
        verify(activityRepository)
                .findFirstByStatusAndSaleEndTimeAfterOrderByPublishedAtDesc(
                        eq(ActivityStatus.PUBLISHED),
                        any(LocalDateTime.class)
                );
    }

    @Test
    void currentActivityFailsWhenNoUnfinishedPublishedActivityExists() {
        when(activityRepository.findFirstByStatusAndSaleEndTimeAfterOrderByPublishedAtDesc(
                eq(ActivityStatus.PUBLISHED),
                any(LocalDateTime.class)
        )).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> fanActivityService.getCurrentActivity()
        );

        assertEquals("当前没有进行中或即将开始的活动", exception.getReason());
    }

    private ActivityEntity activeActivity() {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(20L);
        activity.setAlbumId(10L);
        activity.setName("限量专辑活动");
        activity.setPrice(new BigDecimal("188.00"));
        activity.setTotalStock(50);
        activity.setPurchaseLimit(1);
        activity.setPaymentTimeoutMinutes(15);
        activity.setSaleStartTime(LocalDateTime.now().minusMinutes(1));
        activity.setSaleEndTime(LocalDateTime.now().plusHours(1));
        activity.setStatus(ActivityStatus.PUBLISHED);
        return activity;
    }

    private AlbumEntity album() {
        AlbumEntity album = new AlbumEntity();
        album.setId(10L);
        album.setName("限量专辑");
        album.setArtistName("LAST");
        album.setDescription("专辑简介");
        return album;
    }
}
