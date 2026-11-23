package com.album.last.order.followup;

import com.album.last.order.service.ReconciliationRequiredException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class FollowupRecoveryService {
    private final OrderFollowupTaskRepository tasks;
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(Long id, RuntimeException failure) {
        var task = tasks.findByIdForUpdate(id).orElse(null);
        if (task == null || task.isCompleted() || Boolean.TRUE.equals(task.getReviewRequired())) return;
        record(task, failure);
    }
    public static void record(OrderFollowupTask task, RuntimeException failure) {
        int count = Math.min(1000, task.getRetryCount() + 1);
        task.setRetryCount(count);
        task.setReviewRequired(failure instanceof ReconciliationRequiredException || count >= 10);
        task.setNextRetryAt(LocalDateTime.now().plusSeconds(Math.min(300, 5L << Math.min(count - 1, 6))));
        String detail = failure.getClass().getSimpleName() + ": " + failure.getMessage();
        task.setLastError(detail.substring(0, Math.min(detail.length(), 1000)));
        log.error("Followup failed: taskId={}, attempts={}, reviewRequired={}", task.getId(), count, task.getReviewRequired(), failure);
    }
}
