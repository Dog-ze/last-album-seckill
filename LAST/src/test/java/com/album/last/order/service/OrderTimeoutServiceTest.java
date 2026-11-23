package com.album.last.order.service;

import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderTimeoutServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private WaitlistFulfillmentService waitlistFulfillmentService;

    @InjectMocks
    private OrderTimeoutService orderTimeoutService;

    @Test
    void expiredPendingOrderIsClosedBySystem() {
        OrderEntity order = pendingOrder(10L);
        order.setPaymentDeadline(LocalDateTime.now().minusSeconds(1));
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        boolean closed = orderTimeoutService.closeIfExpired(10L);

        assertTrue(closed);
        assertEquals(OrderStatus.CLOSED, order.getStatus());
        assertEquals("支付超时", order.getCloseReason());
        assertNotNull(order.getClosedAt());
        verify(orderRepository).save(order);
        verify(waitlistFulfillmentService)
                .enqueueAfterExpired(order);
    }

    @Test
    void paidOrderIsNotClosedAgainWhenTimeoutMessageIsDelivered() {
        OrderEntity order = pendingOrder(10L);
        order.setStatus(OrderStatus.PAID);
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        boolean closed = orderTimeoutService.closeIfExpired(10L);

        assertFalse(closed);
        assertEquals(OrderStatus.PAID, order.getStatus());
        verify(orderRepository, never()).save(order);
    }

    private OrderEntity pendingOrder(Long orderId) {
        OrderEntity order = new OrderEntity();
        order.setId(orderId);
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(15));
        return order;
    }
}
