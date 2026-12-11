package com.album.last.order.refund;

import com.album.last.order.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminRefundReviewHistoryItem(
        Long requestId,
        String orderNo,
        Long fanId,
        Long merchantId,
        BigDecimal totalAmount,
        OrderStatus orderStatus,
        String reason,
        LocalDateTime appliedAt,
        RefundRequestStatus status,
        Long reviewerId,
        String reviewerUsername,
        LocalDateTime decidedAt,
        String decisionReason,
        String merchantRejectionReason,
        LocalDateTime merchantRejectedAt
) {}
