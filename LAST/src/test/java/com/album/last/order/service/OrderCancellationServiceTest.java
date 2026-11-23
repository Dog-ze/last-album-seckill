package com.album.last.order.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderSource;
import com.album.last.order.OrderStatus;
import com.album.last.user.UserRole;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 单元测试：检查业务分支；不把 Mockito 调用视为真实数据库事务或锁测试。 */
@ExtendWith(MockitoExtension.class)
class OrderCancellationServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 5, 12, 0);
    @Mock private OrderRepository orders;
    @Mock private WaitlistFulfillmentService fulfillment;
    @InjectMocks private OrderCancellationService service;

    @ParameterizedTest
    @EnumSource(OrderSource.class)
    void ownerCanCancelEitherSourceBeforeDeadline(OrderSource source) {
        OrderEntity order = order(source);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            service.cancelPendingOrder(user(1L), 10L);
        }

        assertEquals(OrderStatus.CLOSED, order.getStatus());
        assertEquals("用户主动取消", order.getCloseReason());
        assertEquals(NOW, order.getClosedAt());
        assertNull(order.getPaidAt());
        verify(orders).save(order);
        verify(fulfillment).fulfillAfterOrderCancelled(order, NOW);
        verify(fulfillment, never()).fulfillAfterOrderClosed(any(), any());
    }

    @Test
    void missingOrderReturnsNotFoundWithoutReleasingAnything() {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.cancelPendingOrder(user(1L), 10L));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(orders, never()).save(any());
        verifyNoInteractions(fulfillment);
    }

    @Test
    void anotherUserCannotCancelOwnersOrder() {
        OrderEntity order = order(OrderSource.SECKILL);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.cancelPendingOrder(user(2L), 10L));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());
        assertNull(order.getClosedAt());
        verify(orders, never()).save(any());
        verifyNoInteractions(fulfillment);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"PAID", "CLOSED"})
    void terminalOrPaidOrderCannotBeCancelledInThisStage(OrderStatus status) {
        OrderEntity order = order(OrderSource.SECKILL);
        order.setStatus(status);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.cancelPendingOrder(user(1L), 10L));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(status, order.getStatus());
        verify(orders, never()).save(any());
        verifyNoInteractions(fulfillment);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0})
    void deadlineReachedOrPassedRejectsCancellation(long nanosecondsFromNow) {
        OrderEntity order = order(OrderSource.SECKILL);
        order.setPaymentDeadline(NOW.plusNanos(nanosecondsFromNow));
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            ResponseStatusException error = assertThrows(ResponseStatusException.class,
                    () -> service.cancelPendingOrder(user(1L), 10L));
            assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        }
        assertEquals(OrderStatus.PENDING_PAYMENT, order.getStatus());
        assertNull(order.getClosedAt());
        verify(orders, never()).save(any());
        verifyNoInteractions(fulfillment);
    }

    @Test
    void oneNanosecondBeforeDeadlineStillAllowsCancellation() {
        OrderEntity order = order(OrderSource.SECKILL);
        order.setPaymentDeadline(NOW.plusNanos(1));
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            service.cancelPendingOrder(user(1L), 10L);
        }
        assertEquals(OrderStatus.CLOSED, order.getStatus());
        verify(fulfillment).fulfillAfterOrderCancelled(order, NOW);
    }

    @Test
    void repeatedCancellationDoesNotReleaseOrOfferTwice() {
        OrderEntity order = order(OrderSource.SECKILL);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            service.cancelPendingOrder(user(1L), 10L);
            ResponseStatusException error = assertThrows(ResponseStatusException.class,
                    () -> service.cancelPendingOrder(user(1L), 10L));
            assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        }
        verify(orders, times(1)).save(order);
        verify(fulfillment, times(1)).fulfillAfterOrderCancelled(order, NOW);
    }

    @Test
    void databaseSaveFailureDoesNotStartRedisRelease() {
        OrderEntity order = order(OrderSource.SECKILL);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        IllegalStateException failure = new IllegalStateException("database unavailable");
        when(orders.save(order)).thenThrow(failure);
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> service.cancelPendingOrder(user(1L), 10L)));
        }
        verifyNoInteractions(fulfillment);
    }

    @Test
    void downstreamFailureIsNotReportedAsSuccessfulCancellation() {
        OrderEntity order = order(OrderSource.SECKILL);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        IllegalStateException failure = new IllegalStateException("redis unavailable");
        doThrow(failure).when(fulfillment).fulfillAfterOrderCancelled(order, NOW);
        try (MockedStatic<LocalDateTime> clock = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(LocalDateTime::now).thenReturn(NOW);
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> service.cancelPendingOrder(user(1L), 10L)));
        }
        // 这里只验证错误传播；普通单元测试不会执行 Spring 事务回滚。
    }

    private LoginUser user(Long id) {
        return new LoginUser(id, "fan" + id, UserRole.FAN);
    }

    private OrderEntity order(OrderSource source) {
        OrderEntity order = new OrderEntity();
        order.setId(10L);
        order.setOrderNo("TEST-CANCEL-10");
        order.setActivityId(2L);
        order.setUserId(1L);
        order.setMerchantId(3L);
        order.setAlbumId(5L);
        order.setSource(source);
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setQuantity(1);
        order.setUnitPrice(new BigDecimal("188.00"));
        order.setTotalAmount(new BigDecimal("188.00"));
        order.setCreatedAt(NOW.minusMinutes(1));
        order.setUpdatedAt(order.getCreatedAt());
        order.setPaymentDeadline(NOW.plusMinutes(14));
        return order;
    }
}
