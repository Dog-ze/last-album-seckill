package com.album.last.order.service;

/** A deterministic ownership/integrity conflict: retrying cannot repair the data. */
public class ReconciliationRequiredException extends IllegalStateException {
    public ReconciliationRequiredException(String message) { super(message); }
}
