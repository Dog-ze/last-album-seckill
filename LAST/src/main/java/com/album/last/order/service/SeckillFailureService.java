package com.album.last.order.service;

import com.album.last.order.seckill.SeckillCompensationType;
import com.album.last.order.seckill.message.SeckillMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;

/** No outer transaction: delegate calls return only after their independent commits. */
@Service
@RequiredArgsConstructor
public class SeckillFailureService {
    private final RequestCompensationService compensation;
    private final DuplicateOrderCompensationService duplicateCompensation;
    private final RequestRecoveryService recovery;

    public void markFailedAndRollback(SeckillMessage message, String reason) {
        attempt(message.requestId(), () -> finish(compensation.begin(message.requestId(), message, reason, null, false)));
    }
    public void markDuplicateAndRollback(SeckillMessage message) {
        attempt(message.requestId(), () -> {
            if (duplicateCompensation.reject(message)) duplicateCompensation.compensate(message);
            else finish(compensation.begin(message.requestId(), message, null, null, true));
        });
    }
    public void resumeCompensation(SeckillMessage message) {
        attempt(message.requestId(), () -> finish(compensation.begin(message.requestId(), message, null, null, true)));
    }
    public void processExpiredRequest(String requestId, LocalDateTime cutoff) {
        attempt(requestId, () -> finish(compensation.begin(requestId, null, "等待建单超时，取消请求", cutoff, false)));
    }
    public void rollbackUnsaved(SeckillMessage message) { compensation.rollbackUnsaved(message); }
    private void attempt(String requestId, Runnable action) {
        try { action.run(); }
        catch (RuntimeException failure) {
            try { recovery.failed(requestId, failure); }
            catch (RuntimeException recordingFailure) { failure.addSuppressed(recordingFailure); }
            throw failure;
        }
    }
    private void finish(RequestCompensationService.Decision decision) {
        if (decision == null) return;
        if (decision.type() == SeckillCompensationType.DUPLICATE) duplicateCompensation.compensate(decision.message());
        else compensation.complete(decision.message());
    }
}
