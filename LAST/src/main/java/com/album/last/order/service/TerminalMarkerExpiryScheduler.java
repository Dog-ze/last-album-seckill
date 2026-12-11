package com.album.last.order.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Component @RequiredArgsConstructor @Slf4j
@ConditionalOnProperty(name = "app.order-followup.enabled", havingValue = "true", matchIfMissing = true)
public class TerminalMarkerExpiryScheduler {
    private final EntityManager em;
    private final TerminalMarkerExpiryService expiry;
    private long requestCursor, taskCursor;
    @Scheduled(fixedDelay = 60000)
    public synchronized void expire() {
        var requests = em.createQuery("select r from SeckillRequestEntity r where r.id > :id and r.markerExpiryProcessedAt is null and r.reservationTracked = true and r.status in :s order by r.id", com.album.last.order.seckill.SeckillRequestEntity.class)
                .setParameter("id", requestCursor).setParameter("s", java.util.List.of(com.album.last.order.seckill.SeckillRequestStatus.SUCCESS, com.album.last.order.seckill.SeckillRequestStatus.FAILED)).setMaxResults(100).getResultList();
        for (var r : requests) {
            try { expiry.request(r.getRequestId()); }
            catch (RuntimeException failure) { log.error("Terminal marker expiry failed: requestId={}", r.getRequestId(), failure); }
            requestCursor = r.getId();
        }
        if (requests.size() < 100) requestCursor = 0;
        var tasks = em.createQuery("select t.id from OrderFollowupTask t where t.id > :id and t.markerExpiryProcessedAt is null and t.completed = true and t.redisDone = true and t.messageDone = true order by t.id", Long.class).setParameter("id", taskCursor).setMaxResults(100).getResultList();
        for (var id : tasks) {
            try { expiry.task(id); }
            catch (RuntimeException failure) { log.error("Terminal marker expiry failed: taskId={}", id, failure); }
            taskCursor = id;
        }
        if (tasks.size() < 100) taskCursor = 0;
    }
}
