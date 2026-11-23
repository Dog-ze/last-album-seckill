package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityRepository;
import com.album.last.activity.ActivityStatus;
import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderRefundServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 8, 15, 0);

    @Mock private OrderRepository orders;
    @Mock private ActivityRepository activities;
    @Mock private WaitlistFulfillmentService fulfillment;

    @InjectMocks private OrderRefundService service;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ownerCanRefundAtSaleStartBeforeFinalFiveMinutes(boolean maintenanceEnabled) {
        OrderEntity order = paidOrder();
        ActivityEntity activity = activity(NOW, NOW.plusMinutes(10));
        activity.setMaintenanceEnabled(maintenanceEnabled);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(activity));

        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            service.refundPaidOrder(owner(), 10L, "与预期不符");
        }

        assertEquals(OrderStatus.REFUNDED, order.getStatus());
        assertEquals(NOW, order.getRefundedAt());
        assertEquals("与预期不符", order.getRefundReason());
        verify(orders).save(order);
        verify(fulfillment).fulfillAfterOrderRefunded(order, NOW);
    }

    @Test
    void refundIsRejectedAtFinalFiveMinuteBoundary() {
        OrderEntity order = paidOrder();
        ActivityEntity activity = activity(NOW.minusMinutes(10), NOW.plusMinutes(5));
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        when(activities.findByIdForUpdate(2L)).thenReturn(Optional.of(activity));

        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            ResponseStatusException error = assertThrows(
                    ResponseStatusException.class,
                    () -> service.refundPaidOrder(owner(), 10L, "与预期不符")
            );
            assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        }

        assertEquals(OrderStatus.PAID, order.getStatus());
        verify(orders, never()).save(order);
    }

    @Test
    void anotherUserCannotRefundOwnersOrder() {
        OrderEntity order = paidOrder();
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.refundPaidOrder(
                        new LoginUser(2L, "fan2", UserRole.FAN),
                        10L,
                        "与预期不符"
                )
        );

        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verify(activities, never()).findByIdForUpdate(2L);
    }

    @Test
    void blankRefundReasonIsRejected() {
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.refundPaidOrder(owner(), 10L, "   ")
        );

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(orders, never()).findByIdForUpdate(10L);
    }

    private LoginUser owner() {
        return new LoginUser(1L, "fan1", UserRole.FAN);
    }

    private OrderEntity paidOrder() {
        OrderEntity order = new OrderEntity();
        order.setId(10L);
        order.setActivityId(2L);
        order.setUserId(1L);
        order.setStatus(OrderStatus.PAID);
        order.setPaidAt(NOW.minusMinutes(1));
        return order;
    }

    private ActivityEntity activity(LocalDateTime start, LocalDateTime end) {
        ActivityEntity activity = new ActivityEntity();
        activity.setId(2L);
        activity.setStatus(ActivityStatus.PUBLISHED);
        activity.setSaleStartTime(start);
        activity.setSaleEndTime(end);
        return activity;
    }
}
