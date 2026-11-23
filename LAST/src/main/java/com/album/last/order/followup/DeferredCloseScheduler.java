package com.album.last.order.followup;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
@ConditionalOnProperty(name = "app.order-followup.enabled", havingValue = "true", matchIfMissing = true)
public class DeferredCloseScheduler {
    private final OrderFollowupTaskRepository tasks;
    private final DeferredClosePlanner planner;
    private final FollowupRecoveryService recovery;
    @Scheduled(fixedDelay = 5000)
    public void plan() {
        for (Long id : tasks.findPlanningIds(LocalDateTime.now(), PageRequest.of(0, 50))) {
            try { planner.plan(id); }
            catch (RuntimeException failure) {
                try { recovery.failed(id, failure); }
                catch (RuntimeException recordingFailure) { failure.addSuppressed(recordingFailure); }
                log.error("Deferred closure planning failed: taskId={}", id, failure);
            }
        }
    }
}
