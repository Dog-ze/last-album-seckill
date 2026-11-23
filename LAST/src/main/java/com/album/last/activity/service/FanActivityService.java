package com.album.last.activity.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.vo.FanActivityDetailResponse;
import com.album.last.activity.vo.FanActivityStatusResponse;
import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.album.AlbumTrackRepository;
import com.album.last.album.vo.AlbumTrackResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@AllArgsConstructor
public class FanActivityService {

    private final ActivityRepository activityRepository;
    private final AlbumRepository albumRepository;
    private final AlbumTrackRepository albumTrackRepository;
    private final ActivityStockService activityStockService;

    /**
     * 仅获取尚未结束的最新已发布活动。
     */
    public FanActivityDetailResponse getCurrentActivity() {
        ActivityEntity activity = activityRepository
                .findFirstByStatusAndSaleEndTimeAfterOrderByPublishedAtDesc(
                        ActivityStatus.PUBLISHED,
                        LocalDateTime.now()
                )
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "当前没有进行中或即将开始的活动"
                ));

        return toDetailResponse(activity);
    }

    /**
     * 获取指定活动的详情。
     *
     * 仅当活动已发布时才允许获取。
     */
    public FanActivityDetailResponse getActivityDetail(Long activityId) {
        return toDetailResponse(getPublishedActivity(activityId));
    }

    /**
     * 获取指定活动的状态。
     *
     * 仅当活动已发布时才允许获取。
     */
    public FanActivityStatusResponse getActivityStatus(Long activityId) {
        ActivityEntity activity = getPublishedActivity(activityId);
        LocalDateTime now = LocalDateTime.now();

        String saleStatus;
        Integer remainingStock;

        if (now.isBefore(activity.getSaleStartTime())) {
            saleStatus = "NOT_STARTED";
            remainingStock = activity.getTotalStock();
        } else if (!now.isBefore(activity.getSaleEndTime())) {
            saleStatus = "ENDED";
            remainingStock = activityStockService.getAvailableStock(activityId);
        } else {
            remainingStock = activityStockService.getAvailableStock(activityId);
            saleStatus = remainingStock <= 0 ? "SOLD_OUT" : "ON_SALE";
        }

        return new FanActivityStatusResponse(
                activity.getId(),
                saleStatus,
                remainingStock,
                activity.getSaleStartTime(),
                activity.getSaleEndTime(),
                now
        );
    }

    /**
     * 将活动实体转换为粉丝端活动详情响应对象。
     */
    private FanActivityDetailResponse toDetailResponse(
            ActivityEntity activity
    ) {
        AlbumEntity album = albumRepository
                .findById(activity.getAlbumId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动关联的专辑不存在"
                ));

        List<AlbumTrackResponse> tracks = albumTrackRepository
                .findByAlbumIdOrderByTrackNoAsc(album.getId())
                .stream()
                .map(AlbumTrackResponse::from)
                .toList();

        return new FanActivityDetailResponse(
                activity.getId(),
                album.getId(),
                activity.getName(),
                activity.getPrice(),
                activity.getTotalStock(),
                1,
                activity.getPaymentTimeoutMinutes(),
                activity.getSaleStartTime(),
                activity.getSaleEndTime(),
                album.getName(),
                album.getArtistName(),
                album.getDescription(),
                album.getCoverUrl(),
                tracks
        );
    }

    /**
     * 获取指定活动的已发布实体。
     *
     * 若活动不存在或未发布，则抛出异常。
     */
    private ActivityEntity getPublishedActivity(Long activityId) {
        ActivityEntity activity = activityRepository
                .findById(activityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "活动不存在"
                ));

        if (activity.getStatus() != ActivityStatus.PUBLISHED) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "活动暂未发布"
            );
        }

        return activity;
    }
}
