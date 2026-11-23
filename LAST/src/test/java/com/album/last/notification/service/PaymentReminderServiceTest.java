package com.album.last.notification.service;

import com.album.last.order.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class PaymentReminderServiceTest {
    @Mock OrderRepository orders;
    @Mock NotificationService notifications;
    @InjectMocks PaymentReminderService service;

    @Test void pendingOrderWithinWindowIsRemindedOnlyOnce() {
        var now = LocalDateTime.now();
        var order = new OrderEntity(); order.setId(3L); order.setUserId(7L); order.setStatus(OrderStatus.PENDING_PAYMENT); order.setPaymentDeadline(now.plusMinutes(2));
        when(orders.findByIdForUpdate(3L)).thenReturn(Optional.of(order));
        assertTrue(service.remind(3L));
        assertNotNull(order.getPaymentReminderSentAt());
        assertFalse(service.remind(3L));
        verify(notifications, times(1)).createPaymentReminder(order);
    }
    @Test void doesNotRemindAlreadyPaidOrExpiredOrders() {
        var order = new OrderEntity(); order.setStatus(OrderStatus.PAID); order.setPaymentDeadline(LocalDateTime.now().plusMinutes(1));
        when(orders.findByIdForUpdate(3L)).thenReturn(Optional.of(order));
        assertFalse(service.remind(3L));
        order.setStatus(OrderStatus.PENDING_PAYMENT); order.setPaymentDeadline(LocalDateTime.now().minusSeconds(1));
        assertFalse(service.remind(3L));
        verifyNoInteractions(notifications);
    }
    @Test void doesNotRemindOutsideFiveMinuteWindow() {
        var order = new OrderEntity(); order.setStatus(OrderStatus.PENDING_PAYMENT); order.setPaymentDeadline(LocalDateTime.now().plusMinutes(6));
        when(orders.findByIdForUpdate(3L)).thenReturn(Optional.of(order));
        assertFalse(service.remind(3L));
        verifyNoInteractions(notifications);
    }
}
