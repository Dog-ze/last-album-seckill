package com.album.last.support.ai;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.deepseek.platform.replies.enabled",
        havingValue = "true", matchIfMissing = true)
public class FanPlatformAiExecutorConfiguration {
    @Bean(name = "fanPlatformAiExecutor")
    public ThreadPoolTaskExecutor fanPlatformAiExecutor(
            @Value("${app.deepseek.platform.worker-count:4}") int workerCount) {
        if (workerCount < 1) throw new IllegalArgumentException("AI worker count must be positive");
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workerCount);
        executor.setMaxPoolSize(workerCount);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("platform-ai-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(75);
        return executor;
    }
}
