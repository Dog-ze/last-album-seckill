package com.album.last.order.seckill;

import com.album.last.order.service.SeckillFailureService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.seckill-cleanup.enabled", havingValue = "true")
public class SeckillRequestCleanupScheduler {
    private final SeckillRequestRepository requests;
    private final SeckillFailureService failures;
    private final int staleSeconds, batchSize, maxBatches;
    private LocalDateTime cutoff;
    private long afterId, upperId;

    public SeckillRequestCleanupScheduler(SeckillRequestRepository requests, SeckillFailureService failures,
            @Value("${app.seckill-cleanup.stale-after-seconds:120}") int staleSeconds,
            @Value("${app.seckill-cleanup.batch-size:100}") int batchSize,
            @Value("${app.seckill-cleanup.max-batches-per-run:5}") int maxBatches,
            @Value("${app.seckill-cleanup.fixed-delay-ms:30000}") long delay) {
        if (staleSeconds < 1 || staleSeconds > 86400 || batchSize < 1 || batchSize > 1000
                || maxBatches < 1 || maxBatches > 100 || delay < 1000 || delay > 86400000)
            throw new IllegalArgumentException("Invalid seckill cleanup limits");
        this.requests = requests; this.failures = failures;
        this.staleSeconds = staleSeconds; this.batchSize = batchSize; this.maxBatches = maxBatches;
    }

    @Scheduled(fixedDelayString = "${app.seckill-cleanup.fixed-delay-ms:30000}")
    public synchronized void cleanup() {
        if (cutoff == null) {
            upperId = requests.findScanUpperBound();
            cutoff = LocalDateTime.now().minusSeconds(staleSeconds);
            afterId = 0;
        }
        for (int batch = 0; batch < maxBatches; batch++) {
            var rows = requests.findCleanupBatch(List.of(SeckillRequestStatus.PROCESSING, SeckillRequestStatus.COMPENSATING),
                    cutoff, afterId, upperId, PageRequest.of(0, batchSize));
            if (rows.isEmpty()) { cutoff = null; return; }
            for (var row : rows) {
                try { failures.processExpiredRequest(row.getRequestId(), cutoff); }
                catch (RuntimeException exception) {
                    log.error("Seckill cleanup failed: requestId={}", row.getRequestId(), exception);
                } finally { afterId = row.getId(); }
            }
            if (afterId >= upperId || rows.size() < batchSize) { cutoff = null; return; }
        }
        // Keep the cursor and cutoff across ticks, including when every item failed.
    }
}
