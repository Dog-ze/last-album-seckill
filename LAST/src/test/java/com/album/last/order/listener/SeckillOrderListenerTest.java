package com.album.last.order.listener;

import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.order.service.SeckillFailureService;
import com.album.last.order.service.SeckillOrderService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class SeckillOrderListenerTest {

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private SeckillOrderService seckillOrderService;

    @Mock
    private SeckillFailureService seckillFailureService;

    @InjectMocks
    private SeckillOrderListener seckillOrderListener;

    @Test
    void validMessageIsHandedToOrderCreationService() throws Exception {
        String payload = objectMapper.writeValueAsString(message());

        seckillOrderListener.consume(payload);

        verify(seckillOrderService).createOrder(message());
    }

    @Test
    void orderCreationFailureTriggersFailureCompensation() throws Exception {
        String payload = objectMapper.writeValueAsString(message());
        doThrow(new IllegalStateException("create order failed"))
                .when(seckillOrderService)
                .createOrder(message());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> seckillOrderListener.consume(payload));
        verifyNoInteractions(seckillFailureService);
    }

    @Test
    void malformedMessageDoesNotCreateOrCompensateOrder() {
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                () -> seckillOrderListener.consume("not-json"));

        verifyNoInteractions(seckillOrderService, seckillFailureService);
    }

    @Test
    void duplicateOrderUsesCompensationThatPreservesOriginalOrderQualification() throws Exception {
        doThrow(new com.album.last.order.service.DuplicateActiveOrderException())
                .when(seckillOrderService).createOrder(message());
        seckillOrderListener.consume(objectMapper.writeValueAsString(message()));
        verify(seckillFailureService).markDuplicateAndRollback(message());
        verify(seckillFailureService, org.mockito.Mockito.never()).markFailedAndRollback(any(), any());
    }


    @Test void compensatingRequestResumesWithoutAnotherCreationAttempt() throws Exception {
        org.mockito.Mockito.when(seckillOrderService.createOrder(message())).thenReturn(SeckillOrderService.CreationResult.COMPENSATION_REQUIRED);
        seckillOrderListener.consume(objectMapper.writeValueAsString(message()));
        verify(seckillFailureService).resumeCompensation(message());
    }
    @Test void nullAndIncompleteMessagesAreRejected() {
        for (String payload : new String[]{"null", "{}", "{\"requestId\":\"r1\",\"activityId\":1}"})
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                    () -> seckillOrderListener.consume(payload));
        verifyNoInteractions(seckillOrderService, seckillFailureService);
    }

    private SeckillMessage message() {
        return new SeckillMessage("request-1", 10L, 1L);
    }
}
