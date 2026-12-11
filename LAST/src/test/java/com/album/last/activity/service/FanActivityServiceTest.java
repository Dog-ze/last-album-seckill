package com.album.last.activity.service;

import com.album.last.order.seckill.SeckillRedisKeys;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.FanActivityListRepository;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.album.AlbumTrackRepository;
import com.album.last.activity.vo.FanActivityDetailResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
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

    @Mock
    private ValueOperations<String, String> redisValues;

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

    @Test
    void listKeepsHealthyActivitiesVisibleWhenAnotherStockIsMissingOrRedisIsDown() {
        var listRepository = mock(FanActivityListRepository.class);
        var stocks = redisBackedStocks();
        var listService = new FanActivityListService(listRepository, albumRepository, stocks);
        var healthy = activeActivity();
        var missing = activeActivity();
        missing.setId(21L);
        var upcoming = activeActivity();
        upcoming.setId(22L);
        upcoming.setSaleStartTime(LocalDateTime.now().plusMinutes(30));
        when(listRepository.searchPublishedActivities(eq(ActivityStatus.PUBLISHED), any(), eq(""), any()))
                .thenReturn(new PageImpl<>(List.of(healthy, missing, upcoming)));
        when(albumRepository.findAllById(List.of(10L))).thenReturn(List.of(album()));
        when(redisValues.multiGet(List.of(stocks.getStockKey(20L), stocks.getStockKey(21L))))
                .thenReturn(Arrays.asList("4", null))
                .thenThrow(new RedisConnectionFailureException("test connection failure"))
                .thenReturn(List.of("4", "0"));

        assertEquals(List.of("ON_SALE", "STOCK_UNAVAILABLE", "NOT_STARTED"), listStatuses(listService));
        assertEquals(List.of("STOCK_UNAVAILABLE", "STOCK_UNAVAILABLE", "NOT_STARTED"), listStatuses(listService));
        assertEquals(List.of("ON_SALE", "SOLD_OUT", "NOT_STARTED"), listStatuses(listService));
    }

    @Test
    void detailsDistinguishUnknownStockFromZeroAndRecoverWhenStockReturns() {
        var stocks = redisBackedStocks();
        var service = new FanActivityService(activityRepository, albumRepository, albumTrackRepository, stocks);
        var activity = activeActivity();
        when(activityRepository.findById(20L)).thenReturn(Optional.of(activity));
        when(redisValues.multiGet(List.of(stocks.getStockKey(20L))))
                .thenReturn(Arrays.asList((String) null), List.of("invalid"), List.of("-1"), List.of("51"))
                .thenThrow(new RedisConnectionFailureException("test connection failure"))
                .thenReturn(List.of("0"), List.of("4"))
                .thenThrow(new RedisConnectionFailureException("test connection failure"));

        for (int read = 0; read < 5; read++) {
            var status = service.getActivityStatus(20L);
            assertEquals("STOCK_UNAVAILABLE", status.getSaleStatus());
            assertNull(status.getRemainingStock());
        }
        var soldOut = service.getActivityStatus(20L);
        assertEquals("SOLD_OUT", soldOut.getSaleStatus());
        assertEquals(0, soldOut.getRemainingStock());
        var onSale = service.getActivityStatus(20L);
        assertEquals("ON_SALE", onSale.getSaleStatus());
        assertEquals(4, onSale.getRemainingStock());

        activity.setSaleEndTime(LocalDateTime.now().minusSeconds(1));
        var ended = service.getActivityStatus(20L);
        assertEquals("ENDED", ended.getSaleStatus());
        assertNull(ended.getRemainingStock());
    }

    private ActivityStockService redisBackedStocks() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenReturn(redisValues);
        return new ActivityStockService(new SeckillRedisKeys(false), redis);
    }

    private List<String> listStatuses(FanActivityListService service) {
        return service.getActivities("", 0, 20).items().stream()
                .map(FanActivityListService.ActivityListItemResponse::saleStatus)
                .toList();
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
