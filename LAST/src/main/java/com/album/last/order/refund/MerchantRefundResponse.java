package com.album.last.order.refund;

import com.album.last.order.OrderEntity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record MerchantRefundResponse(
        Long id, Long orderId, String orderNo, BigDecimal totalAmount,
        RefundRequestStatus status, String reason, String decisionReason,
        LocalDateTime appliedAt, LocalDateTime decidedAt, LocalDateTime remindedAt
) {
    public static MerchantRefundResponse from(RefundRequestEntity request, OrderEntity order) {
        return new MerchantRefundResponse(
                request.getId(), order.getId(), order.getOrderNo(), order.getTotalAmount(),
                request.getStatus(), request.getReason(), request.getDecisionReason(),
                request.getAppliedAt(), request.getDecidedAt(), request.getRemindedAt()
        );
    }
}
