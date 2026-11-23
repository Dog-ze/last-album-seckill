package com.album.last.order.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;

import java.util.Map;

@Configuration
public class SeckillRabbitConfig {

    public static final String SECKILL_EXCHANGE = "seckill.exchange";
    public static final String SECKILL_QUEUE = "seckill.order.queue";
    public static final String SECKILL_ROUTING_KEY = "seckill.order";

    public static final String ORDER_TIMEOUT_DELAY_EXCHANGE = "order.timeout.delay.exchange";
    public static final String ORDER_TIMEOUT_DELAY_QUEUE = "order.timeout.delay.queue";
    public static final String ORDER_TIMEOUT_DELAY_ROUTING_KEY = "order.timeout.delay";
    public static final String ORDER_TIMEOUT_EXCHANGE = "order.timeout.exchange";
    public static final String ORDER_TIMEOUT_QUEUE = "order.timeout.queue";
    public static final String ORDER_TIMEOUT_ROUTING_KEY = "order.timeout";
    public static final int ORDER_PAYMENT_TIMEOUT_MILLIS = com.album.last.common.PaymentPolicy.TIMEOUT_MILLIS;

    /**
     * 声明秒杀交换机
     * @return
     */
    @Bean
    public DirectExchange seckillExchange() {
        return new DirectExchange(SECKILL_EXCHANGE, true, false);
    }

    /**
     * 声明秒杀订单队列
     * @return
     */
    @Bean
    public Queue seckillOrderQueue() {
        return new Queue(SECKILL_QUEUE, true);
    }

    /**
     * 将秒杀订单队列绑定到秒杀交换机上
     * @param seckillOrderQueue
     * @param seckillExchange
     * @return
     */
    @Bean
    public Binding seckillOrderBinding(
            @Qualifier("seckillOrderQueue") Queue seckillOrderQueue,
            @Qualifier("seckillExchange") DirectExchange seckillExchange
    ) {
        return BindingBuilder
                .bind(seckillOrderQueue)
                .to(seckillExchange)
                .with(SECKILL_ROUTING_KEY);
    }
    /**
     * 声明订单超时延迟交换机
     * @return
     */
    @Bean
    public DirectExchange orderTimeoutDelayExchange() {
        return new DirectExchange(ORDER_TIMEOUT_DELAY_EXCHANGE, true, false);
    }

    /**
     * 声明订单超时延迟队列
     * @return
     */
    @Bean
    public DirectExchange orderTimeoutExchange() {
        return new DirectExchange(ORDER_TIMEOUT_EXCHANGE, true, false);
    }

    /**
     * 声明订单超时队列
     * @return
     */
    @Bean
    public Queue orderTimeoutDelayQueue() {
        return new Queue(
                ORDER_TIMEOUT_DELAY_QUEUE,
                true,
                false,
                false,
                Map.of(
                        "x-message-ttl", ORDER_PAYMENT_TIMEOUT_MILLIS,
                        "x-dead-letter-exchange", ORDER_TIMEOUT_EXCHANGE,
                        "x-dead-letter-routing-key", ORDER_TIMEOUT_ROUTING_KEY
                )
        );
    }

    /**
     * 声明订单超时队列
     * @return
     */
    @Bean
    public Queue orderTimeoutQueue() {
        return new Queue(ORDER_TIMEOUT_QUEUE, true);
    }

    /**
     * 将订单超时延迟队列绑定到订单超时延迟交换机上
     * @param orderTimeoutDelayQueue
     * @param orderTimeoutDelayExchange
     * @return
     */
    @Bean
    public Binding orderTimeoutDelayBinding(
            @Qualifier("orderTimeoutDelayQueue") Queue orderTimeoutDelayQueue,
            @Qualifier("orderTimeoutDelayExchange") DirectExchange orderTimeoutDelayExchange
    ) {
        return BindingBuilder
                .bind(orderTimeoutDelayQueue)
                .to(orderTimeoutDelayExchange)
                .with(ORDER_TIMEOUT_DELAY_ROUTING_KEY);
    }

    /**
     * 将订单超时队列绑定到订单超时交换机上
     * @param orderTimeoutQueue
     * @param orderTimeoutExchange
     * @return
     */
    @Bean
    public Binding orderTimeoutBinding(
            @Qualifier("orderTimeoutQueue") Queue orderTimeoutQueue,
            @Qualifier("orderTimeoutExchange") DirectExchange orderTimeoutExchange
    ) {
        return BindingBuilder
                .bind(orderTimeoutQueue)
                .to(orderTimeoutExchange)
                .with(ORDER_TIMEOUT_ROUTING_KEY);
    }

    public static final String FAILURE_EXCHANGE = "order.failure.exchange";
    public static final String SECKILL_FAILURE_QUEUE = "seckill.order.failure.queue";
    public static final String TIMEOUT_FAILURE_QUEUE = "order.timeout.failure.queue";

    @Bean
    public DirectExchange orderFailureExchange() { return new DirectExchange(FAILURE_EXCHANGE, true, false); }
    @Bean
    public Queue seckillFailureQueue() { return new Queue(SECKILL_FAILURE_QUEUE, true); }
    @Bean
    public Queue timeoutFailureQueue() { return new Queue(TIMEOUT_FAILURE_QUEUE, true); }
    @Bean
    public Binding seckillFailureBinding(@Qualifier("seckillFailureQueue") Queue queue,
            @Qualifier("orderFailureExchange") DirectExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with("seckill.failed");
    }
    @Bean
    public Binding timeoutFailureBinding(@Qualifier("timeoutFailureQueue") Queue queue,
            @Qualifier("orderFailureExchange") DirectExchange exchange) {
        return BindingBuilder.bind(queue).to(exchange).with("timeout.failed");
    }
}
