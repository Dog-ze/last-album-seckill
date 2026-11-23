package com.album.last.order.followup;

import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class OrderFollowupConfiguration {
    /**
     * 配置 RabbitTemplate，设置确认模式和返回模式
     * @param connectionFactory
     * @return
     */
    @Bean
    public RabbitTemplate rabbitTemplate(CachingConnectionFactory connectionFactory) {
        connectionFactory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        connectionFactory.setPublisherReturns(true);
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMandatory(true);
        return template;
    }

    /**
     * 配置线程池任务调度器，用于处理订单超时任务
     * @return
     */
    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler(@org.springframework.beans.factory.annotation.Value("${app.scheduler.pool-size:8}") int poolSize) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        if (poolSize < 2 || poolSize > 64) throw new IllegalArgumentException("Invalid scheduler pool size");
        scheduler.setPoolSize(poolSize);
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(15);
        scheduler.setThreadNamePrefix("order-scheduler-");
        return scheduler;
    }
}