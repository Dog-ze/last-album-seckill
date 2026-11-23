package com.album.last.order.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.*;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Boot installs this recoverer on listener retry exhaustion. Existing queues
 * need no incompatible argument changes or deletion. */
@Configuration @Slf4j
public class FailedMessageConfiguration {
    @Bean
    public MessageRecoverer messageRecoverer(RabbitTemplate template) {
        return (original, cause) -> {
            String queue = original.getMessageProperties().getConsumerQueue();
            String routing = SeckillRabbitConfig.SECKILL_QUEUE.equals(queue) ? "seckill.failed" : "timeout.failed";
            Message failed = MessageBuilder.fromClonedMessage(original)
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                    .setHeader("x-original-queue", queue == null ? "unknown" : queue)
                    .setHeader("x-failure-class", cause.getClass().getName())
                    .build();
            // A poison message's original TTL must not expire its diagnostic copy.
            failed.getMessageProperties().setExpiration(null);
            CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
            try {
                template.send(SeckillRabbitConfig.FAILURE_EXCHANGE, routing, failed, correlation);
                var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null)
                    throw new IllegalStateException("Failure message was not routed and confirmed");
                log.error("Message retained in failure queue: sourceQueue={}, messageId={}", queue, original.getMessageProperties().getMessageId(), cause);
            } catch (Exception failure) {
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                // Never acknowledge the original if the diagnostic copy was lost.
                throw new ImmediateRequeueAmqpException("Failure queue unavailable; keep original", failure);
            }
        };
    }
}
