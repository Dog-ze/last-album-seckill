package com.album.last.order.service;

import org.slf4j.Logger;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Success events are written only after the database transaction commits. */
public final class OrderAudit {
    private OrderAudit() {}
    public static void committed(Logger logger, String event, String requestId, Long orderId,
                                 Long activityId, Long userId, String result) {
        Runnable write = () -> logger.info("orderAudit event={} requestId={} orderId={} activityId={} userId={} result={}",
                event, requestId, orderId, activityId, userId, result);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { write.run(); }
            });
        } else { write.run(); }
    }
}
