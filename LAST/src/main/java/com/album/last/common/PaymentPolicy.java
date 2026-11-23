package com.album.last.common;

/** The product currently offers a fixed fifteen-minute payment window. */
public final class PaymentPolicy {
    private PaymentPolicy() {}
    public static final int TIMEOUT_MINUTES = 15;
    public static final int TIMEOUT_MILLIS = TIMEOUT_MINUTES * 60 * 1000;
}
