package com.album.last.order.refund;

import java.time.LocalDateTime;

public record RefundRequestResponse(
        Long id,
        Long orderId,
        RefundRequestStatus status,
        LocalDateTime appliedAt,
        String decisionReason
) {
    public static RefundRequestResponse from(RefundRequestEntity request) {
        return new RefundRequestResponse(
                request.getId(), request.getOrderId(), request.getStatus(), request.getAppliedAt(),
                request.getDecisionReason()
        );
    }
}
