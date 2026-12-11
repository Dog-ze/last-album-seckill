package com.album.last.support.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@ConditionalOnProperty(name = "app.deepseek.platform.replies.enabled", havingValue = "true", matchIfMissing = true)
public class FanPlatformAiReplyScheduler {

    private final FanPlatformAiReplyService replies;

    private final ThreadPoolTaskExecutor executor;

    public FanPlatformAiReplyScheduler(FanPlatformAiReplyService replies,
            @Qualifier("fanPlatformAiExecutor") ThreadPoolTaskExecutor executor) {
        this.replies = replies;
        this.executor = executor;
    }

    @Scheduled(fixedDelay = 1000)
    public void poll() {
        for (int index = 0; index < executor.getMaxPoolSize(); index++) {
            try {
                executor.execute(this::processOne);
            } catch (TaskRejectedException busy) {
                return;
            }
        }
    }

    private void processOne() {
        try {
            replies.processNext();
        } catch (RuntimeException failure) {
            log.error("Platform AI worker failed", failure);
        }
    }
}
