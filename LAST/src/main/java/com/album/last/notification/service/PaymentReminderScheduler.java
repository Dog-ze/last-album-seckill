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

    /**
     * 每隔 30 秒看看有没有待付款订单快到截止时间了。
     *
     * 1. 发送付款提醒通知。
     * 2. 更新订单的 paymentReminderSentAt 字段，避免重复发送。
     */
    @Scheduled(fixedDelay = 30_000)
    public void sendReminders() {
        LocalDateTime now = LocalDateTime.now();
        for (Long id : orders.findPaymentReminderIds(OrderStatus.PENDING_PAYMENT, now, now.plusMinutes(5), PageRequest.of(0, 100))) {
            try { reminder.remind(id); }
            catch (RuntimeException e) { log.warn("订单 {} 付款提醒失败，等待下次扫描", id, e); }
        }
    }
}
