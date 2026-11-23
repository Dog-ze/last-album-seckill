package com.album.last.activity.vo;

import com.album.last.album.vo.AlbumTrackResponse;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@AllArgsConstructor
public class FanActivityDetailResponse {

    private Long id;

    private Long albumId;

    private String activityName;

    private BigDecimal price;

    private Integer totalStock;

    private Integer purchaseLimit;

    private Integer paymentTimeoutMinutes;

    private LocalDateTime saleStartTime;

    private LocalDateTime saleEndTime;

    private String albumName;

    private String artistName;

    private String description;

    private String coverUrl;

    private List<AlbumTrackResponse> tracks;
}