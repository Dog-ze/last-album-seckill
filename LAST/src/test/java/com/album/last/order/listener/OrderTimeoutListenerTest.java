package com.album.last.order.listener;
import com.album.last.order.service.OrderTimeoutService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderTimeoutListenerTest {
    final OrderTimeoutService service = mock(OrderTimeoutService.class);
    final OrderTimeoutListener listener = new OrderTimeoutListener(new ObjectMapper(), service);
    @Test void invalidMessagesAreRejected() {
        for (String value : new String[]{"bad", "null", "{}", "{\"orderId\":0}"})
            assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.consume(value));
        verifyNoInteractions(service);
    }
    @Test void closeFailuresStillPropagate() {
        when(service.closeIfExpired(1L)).thenThrow(new IllegalStateException("db down"));
        assertThrows(IllegalStateException.class, () -> listener.consume("{\"orderId\":1}"));
    }
}
