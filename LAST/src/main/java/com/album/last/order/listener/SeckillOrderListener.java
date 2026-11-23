package com.album.last.order.listener;

import com.album.last.order.config.SeckillRabbitConfig;
import com.album.last.order.seckill.message.SeckillMessage;
import com.album.last.order.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SeckillOrderListener {
    private final ObjectMapper objectMapper;
    private final SeckillOrderService seckillOrderService;
    private final SeckillFailureService seckillFailureService;

    @RabbitListener(queues = SeckillRabbitConfig.SECKILL_QUEUE)
    public void consume(String payload) {
        SeckillMessage message;
        try {
            message = objectMapper.readValue(payload, SeckillMessage.class);
            if (message == null) throw new IllegalArgumentException("Null message");
            message.validate();
        } catch (Exception exception) {
            log.error("Invalid seckill message", exception);
            throw new AmqpRejectAndDontRequeueException("Invalid seckill message", exception);
        }
        try {
            if (seckillOrderService.createOrder(message) == SeckillOrderService.CreationResult.COMPENSATION_REQUIRED)
                seckillFailureService.resumeCompensation(message);
        } catch (DuplicateActiveOrderException exception) {
            seckillFailureService.markDuplicateAndRollback(message);
        } catch (RuntimeException exception) {
            log.error("Seckill processing failed: requestId={}", message.requestId(), exception);
            throw exception;
        }
    }
}
