package com.album.last.order.timeout;
import com.album.last.order.*;
import com.album.last.order.followup.OrderFollowupMessage;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class TimeoutOutboxTest {
    @Test void unconfirmedSendRemainsRetryable() {
        var tasks=mock(TimeoutDispatchRepository.class); var orders=mock(OrderRepository.class); var messages=mock(OrderFollowupMessage.class);
        var t=new TimeoutDispatch(); t.setOrderId(1L); t.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        var order=new OrderEntity(); order.setId(1L); order.setStatus(OrderStatus.PENDING_PAYMENT); order.setPaymentDeadline(LocalDateTime.now().plusMinutes(15));
        when(tasks.lock(1L)).thenReturn(Optional.of(t)); when(orders.findById(1L)).thenReturn(Optional.of(order));
        when(messages.sendTimeout(order,-1L)).thenThrow(new IllegalStateException("no broker confirm"));
        new TimeoutDispatchWorker(tasks,orders,messages).dispatch(1L);
        assertFalse(t.isCompleted()); assertEquals(1,t.getAttempts()); assertNotNull(t.getLastError());
        assertEquals(OrderStatus.PENDING_PAYMENT,order.getStatus());
    }
    @Test void closedOrderDoesNotSendOrReleaseStockAgain() {
        var tasks=mock(TimeoutDispatchRepository.class); var orders=mock(OrderRepository.class); var messages=mock(OrderFollowupMessage.class);
        var t=new TimeoutDispatch(); t.setNextAttemptAt(LocalDateTime.now().minusSeconds(1));
        var order=new OrderEntity(); order.setStatus(OrderStatus.CLOSED);
        when(tasks.lock(1L)).thenReturn(Optional.of(t)); when(orders.findById(1L)).thenReturn(Optional.of(order));
        new TimeoutDispatchWorker(tasks,orders,messages).dispatch(1L);
        assertTrue(t.isCompleted()); verifyNoInteractions(messages); verify(orders,never()).save(any());
    }
}
