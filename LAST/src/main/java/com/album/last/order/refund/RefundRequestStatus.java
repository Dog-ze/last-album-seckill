package com.album.last.order.refund;

public enum RefundRequestStatus {
    PENDING_MERCHANT,
    MERCHANT_REJECTED,
    PLATFORM_REVIEW,
    REFUNDED,
    PLATFORM_REJECTED,
    APPEAL_EXPIRED;

    public boolean blocksNewRequest() {
        return switch (this) {
            case PENDING_MERCHANT, MERCHANT_REJECTED, PLATFORM_REVIEW -> true;
            case REFUNDED, PLATFORM_REJECTED, APPEAL_EXPIRED -> false;
        };
    }
}
