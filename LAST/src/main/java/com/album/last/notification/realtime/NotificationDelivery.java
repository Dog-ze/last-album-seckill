package com.album.last.notification.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Optional;

@Component
public class NotificationDelivery {
    private static final Logger log = LoggerFactory.getLogger(NotificationDelivery.class);
    private final NotificationSocket socket;
    private final Optional<NotificationBroadcast> broadcast;

    public NotificationDelivery(NotificationSocket socket, Optional<NotificationBroadcast> broadcast) {
        this.socket = socket;
        this.broadcast = broadcast;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void afterCommit(NotificationCreated event) {
        if (broadcast.isPresent()) {
            try {
                broadcast.get().publish(event);
                return;
            } catch (DataAccessException failure) {
                log.warn("Cannot broadcast notification; notifying local sessions", failure);
            }
        }
        socket.onNotification(event);
    }
}
