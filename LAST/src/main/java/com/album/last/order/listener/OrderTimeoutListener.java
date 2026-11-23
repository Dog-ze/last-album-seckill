package com.album.last.order.listener;

import com.album.last.order.config.SeckillRabbitConfig;
import com.album.last.order.service.OrderTimeoutService;
import com.album.last.order.timeout.message.OrderTimeoutMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AllArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@lombok.extern.slf4j.Slf4j
@Component
@AllArgsConstructor
public class OrderTimeoutListener {

    private final ObjectMapper objectMapper;
    private final OrderTimeoutService orderTimeoutService;

    /**
     * 监听订单超时消息队列。
     * 超时后关闭订单。
     * @param payload
     */
    @RabbitListener(queues = SeckillRabbitConfig.ORDER_TIMEOUT_QUEUE)
    public void consume(String payload) {
        OrderTimeoutMessage message;

        try {
            message = objectMapper.readValue(
                    payload,
                    OrderTimeoutMessage.class
            );
        } catch (Exception exception) {
            log.warn("Invalid order timeout message", exception);
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Invalid order timeout message", exception);
        }

        if (message == null || message.orderId() == null || message.orderId() <= 0)
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Invalid order timeout message");
        orderTimeoutService.closeIfExpired(message.orderId());
    }
}