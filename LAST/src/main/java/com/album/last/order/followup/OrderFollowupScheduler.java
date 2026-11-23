package com.album.last.order.followup;

import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.service.OrderTimeoutService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.order-followup.enabled", havingValue = "true", matchIfMissing = true)
public class OrderFollowupScheduler {
    private final OrderFollowupTaskRepository tasks;
    private final OrderFollowupWorker worker;
    private final OrderRepository orders;
    private final OrderTimeoutService timeoutService;
    private final FollowupRecoveryService recovery;

    /**
     * 每隔 5 秒看看有没有没做完的任务。
     *
     * 1. 将原订单的库存释放到 Redis。
     * 2. 如果有候补订单，创建新的待付款订单，并发送延时消息。
     */
    @Scheduled(fixedDelay = 5_000)
    public void processTasks() {
        for (Long id : tasks.findReadyIds(LocalDateTime.now(), PageRequest.of(0, 50))) {
            try {
                worker.process(id);
            } catch (RuntimeException e) {
                try { recovery.failed(id, e); }
                catch (RuntimeException recordingFailure) { e.addSuppressed(recordingFailure); }
                log.error("订单后续任务 {} 处理失败，将在下次重新尝试", id, e);
            }
        }
    }


    /** 每隔 30 秒看看有没有超时没关闭的订单 */
    private LocalDateTime scanCutoff;
    private long afterId, upperId;
    @Scheduled(fixedDelay = 30_000)
    public synchronized void closeExpiredOrders() {
        if (scanCutoff == null) {
            upperId = orders.findScanUpperBound();
            scanCutoff = LocalDateTime.now();
            afterId = 0;
        }
        var ids = orders.findExpiredBatch(OrderStatus.PENDING_PAYMENT, scanCutoff,
                afterId, upperId, PageRequest.of(0, 100));
        for (Long id : ids) {
            try { timeoutService.closeIfExpired(id); }
            catch (RuntimeException e) { log.error("Failed to close order {}", id, e); }
            finally { afterId = id; }
        }
        if (ids.size() < 100 || afterId >= upperId) scanCutoff = null;
    }
}
