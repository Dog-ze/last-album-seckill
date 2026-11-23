package com.album.last.order.service;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** This attempt failed before Redis was invoked. Do not run stock compensation. */
public class ReservationNotAttemptedException extends ResponseStatusException {
    public ReservationNotAttemptedException(HttpStatus status, String reason, Throwable cause) {
        super(status, reason, cause);
    }
    public ReservationNotAttemptedException(String reason) {
        this(HttpStatus.CONFLICT, reason, null);
    }
}
