package com.album.last.order.refund;

import com.album.last.order.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AdminRefundReviewItem(
        Long requestId, String orderNo, Long fanId, Long merchantId, BigDecimal totalAmount,
        OrderStatus orderStatus, String reason, LocalDateTime appliedAt, LocalDateTime expireAt,
        String merchantRejectionReason, LocalDateTime merchantRejectedAt
) {}
