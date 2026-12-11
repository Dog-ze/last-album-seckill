package com.album.last.notification.service;

import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentReminderScheduler {
    private final OrderRepository orders;
    private final PaymentReminderService reminder;

    @Scheduled(fixedDelay = 30_000)
    public void sendReminders() {
        LocalDateTime start = LocalDateTime.now();
        LocalDateTime end = start.plusMinutes(5);
        LocalDateTime afterDeadline = start;
        long afterId = 0;
        var page = PageRequest.of(0, 100);
        while (true) {
            var batch = orders.findPaymentReminderBatch(OrderStatus.PENDING_PAYMENT,
                    start, end, afterDeadline, afterId, page);
            for (var row : batch) {
                try {
                    reminder.remind(row.getId());
                } catch (RuntimeException failure) {
                    log.warn("Payment reminder failed for order {}", row.getId(), failure);
                }
            }
            if (batch.size() < page.getPageSize()) return;
            var last = batch.get(batch.size() - 1);
            afterDeadline = last.getPaymentDeadline();
            afterId = last.getId();
        }
    }
}
