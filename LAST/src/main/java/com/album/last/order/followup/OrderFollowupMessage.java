package com.album.last.order.followup;

import com.album.last.order.OrderEntity;
import com.album.last.order.config.SeckillRabbitConfig;
import com.album.last.order.timeout.message.OrderTimeoutMessage;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class OrderFollowupMessage {
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    /**
     * 发送订单超时消息到 RabbitMQ 延迟队列。
     * @param order 订单实体
     * @param taskId 任务 ID，用于生成唯一的消息 ID
     * @return 返回 true 表示消息已成功发送，返回 false 表示订单已过期，由定时任务处理
     */
    /** 返回 false 表示到期时间已到，由定时扫描关闭订单。 */
    public boolean sendTimeout(OrderEntity order, Long taskId) {
        long remaining = Duration.between(LocalDateTime.now(), order.getPaymentDeadline()).toMillis();
        if (remaining <= 0) return false;
        try {
            byte[] payload = objectMapper.writeValueAsBytes(new OrderTimeoutMessage(order.getId()));
            Message message = MessageBuilder.withBody(payload)
                    .setContentType("application/json")
                    .setContentEncoding("UTF-8")
                    .setMessageId("order-followup-" + taskId)
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                    .setExpiration(Long.toString(remaining))
                    .build();
            CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
            rabbitTemplate.send(SeckillRabbitConfig.ORDER_TIMEOUT_DELAY_EXCHANGE,
                    SeckillRabbitConfig.ORDER_TIMEOUT_DELAY_ROUTING_KEY, message, correlation);
            CorrelationData.Confirm confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null) {
                throw new IllegalStateException("超时消息未被 RabbitMQ 接收或未路由到队列");
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待消息确认时被中断", e);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("超时消息序列化失败", e);
        } catch (Exception e) {
            throw new IllegalStateException("超时消息发送失败", e);
        }
    }
}