package com.album.last.activity.vo;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class ActivityResponse {

    private Long id;
    private Long merchantId;
    private Long albumId;
    private String name;
    private BigDecimal price;
    private Integer totalStock;
    // 可用库存
    private Integer availableStock;
    // 每人限购数量
    private Integer purchaseLimit;
    // 支付超时时间（分钟）
    private Integer paymentTimeoutMinutes;
    private LocalDateTime saleStartTime;
    private LocalDateTime saleEndTime;
    private ActivityStatus status;
    private String rejectReason;
    private LocalDateTime reviewedAt;
    private LocalDateTime publishedAt;
    private LocalDateTime createdAt;

    public static ActivityResponse from(ActivityEntity activity) {
        boolean published = activity.getPublishedAt() != null
                || activity.getStatus() == ActivityStatus.PUBLISHED
                || activity.getStatus() == ActivityStatus.FINISHED;
        return from(activity, published ? null : activity.getTotalStock());
    }

    public static ActivityResponse from(ActivityEntity activity, Integer displayStock) {
        return new ActivityResponse(
                activity.getId(),
                activity.getMerchantId(),
                activity.getAlbumId(),
                activity.getName(),
                activity.getPrice(),
                activity.getTotalStock(),
                displayStock,
                1,
                activity.getPaymentTimeoutMinutes(),
                activity.getSaleStartTime(),
                activity.getSaleEndTime(),
                activity.getStatus(),
                activity.getRejectReason(),
                activity.getReviewedAt(),
                activity.getPublishedAt(),
                activity.getCreatedAt()
        );
    }
}
