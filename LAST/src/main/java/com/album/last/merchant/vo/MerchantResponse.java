package com.album.last.merchant.vo;

import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class MerchantResponse {

    private Long id;

    private Long userId;

    private String merchantName;

    private String contactName;

    private String contactPhone;

    private String description;

    private MerchantStatus status;

    private String rejectReason;

    private LocalDateTime createdAt;

    private LocalDateTime reviewedAt;

    public static MerchantResponse from(MerchantEntity merchant) {
        return new MerchantResponse(
                merchant.getId(),
                merchant.getUserId(),
                merchant.getMerchantName(),
                merchant.getContactName(),
                merchant.getContactPhone(),
                merchant.getDescription(),
                merchant.getStatus(),
                merchant.getRejectReason(),
                merchant.getCreatedAt(),
                merchant.getReviewedAt()
        );
    }
}