package com.album.last.support.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;


@Service
@Slf4j
@ConditionalOnProperty(name = "app.deepseek.platform.replies.enabled", havingValue = "true", matchIfMissing = true)
public class FanPlatformAiReplyService {

    private final FanPlatformAiTaskStore tasks;
    private final FanPlatformAnswerService answers;
    private final long leaseSeconds;

    public FanPlatformAiReplyService(FanPlatformAiTaskStore tasks, FanPlatformAnswerService answers,
                                     @Value("${app.deepseek.timeout-seconds:30}") long timeoutSeconds) {
        this.tasks = tasks;
        this.answers = answers;
        this.leaseSeconds = Math.addExact(Math.multiplyExact(timeoutSeconds, 2L), 20L);
    }

    /** 处理一条待回复消息，页面正文由后端知识库或业务查询生成。 */
    public void processNext() {
        for (int claimTry = 0; claimTry < 3; claimTry++) {
            var candidate = tasks.next();
            if (candidate.isEmpty()) return;
            var attempt = tasks.claim(candidate.get(), leaseSeconds);
            if (attempt.isPresent()) {
                reply(attempt.get());
                return;
            }
        }
    }

    private void reply(FanPlatformAiTaskStore.Attempt current) {
        FanPlatformAnswerService.Answer answer;
        try {
            // Keep the model request outside the claim and completion transactions.
            answer = answers.answer(current);
        } catch (RuntimeException failure) {
            log.warn("Platform AI reply failed for fan message {} on attempt {}: {}",
                    current.task().messageId(), current.number(), failure.getClass().getSimpleName());
            tasks.fail(current);
            return;
        }

        tasks.complete(current, answer);
    }
}
