package com.album.last.notification.service;

import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentReminderService {
    private final OrderRepository orders;
    private final NotificationService notifications;

    /** 在订单锁内再次检查付款状态；提醒与标记在同一事务中提交。 */
    @Transactional
    public boolean remind(Long orderId) {
        OrderEntity order = orders.findByIdForUpdate(orderId).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        if (order == null || order.getStatus() != OrderStatus.PENDING_PAYMENT
                || order.getPaymentReminderSentAt() != null || order.getPaymentDeadline() == null
                || !order.getPaymentDeadline().isAfter(now)
                || order.getPaymentDeadline().isAfter(now.plusMinutes(5))) return false;
        notifications.createPaymentReminder(order);
        order.setPaymentReminderSentAt(now);
        orders.save(order);
        return true;
    }
}
