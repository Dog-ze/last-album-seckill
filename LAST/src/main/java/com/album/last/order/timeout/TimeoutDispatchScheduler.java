package com.album.last.order.timeout;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDateTime;
@Component @RequiredArgsConstructor @Slf4j
@ConditionalOnProperty(name = "app.order-followup.enabled", havingValue = "true", matchIfMissing = true)
public class TimeoutDispatchScheduler {
    private final TimeoutDispatchRepository tasks;
    private final TimeoutDispatchWorker worker;
    @Scheduled(fixedDelay = 5000)
    public void dispatch() {
        for (Long id : tasks.ready(LocalDateTime.now(), PageRequest.of(0, 50))) {
            try { worker.dispatch(id); }
            catch (RuntimeException e) { log.error("Timeout outbox transaction failed: orderId={}", id, e); }
        }
    }
}
