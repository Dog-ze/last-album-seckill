package com.album.last.order.timeout;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.followup.OrderFollowupMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
@Service @RequiredArgsConstructor @Slf4j
public class TimeoutDispatchWorker {
    private final TimeoutDispatchRepository dispatches;
    private final OrderRepository orders;
    private final OrderFollowupMessage messages;
    @Transactional
    public void dispatch(Long id) {
        var task = dispatches.lock(id).orElse(null);
        if (task == null || task.isCompleted() || task.isReviewRequired() || task.getNextAttemptAt().isAfter(LocalDateTime.now())) return;
        try {
            var order = orders.findById(id).orElseThrow(() -> new IllegalStateException("Outbox order missing"));
            if (order.getStatus() == OrderStatus.PENDING_PAYMENT && order.getPaymentDeadline().isAfter(LocalDateTime.now()))
                messages.sendTimeout(order, -id);
            task.setCompleted(true);
            task.setLastError(null);
        } catch (RuntimeException failure) {
            int attempts = Math.min(1000, task.getAttempts() + 1);
            task.setAttempts(attempts);
            task.setReviewRequired(attempts >= 10);
            task.setNextAttemptAt(LocalDateTime.now().plusSeconds(Math.min(300, 5L << Math.min(attempts - 1, 6))));
            String error = failure.getClass().getSimpleName() + ": " + failure.getMessage();
            task.setLastError(error.substring(0, Math.min(1000, error.length())));
            log.error("Timeout outbox failed: orderId={}, attempts={}", id, attempts, failure);
        }
    }
}
