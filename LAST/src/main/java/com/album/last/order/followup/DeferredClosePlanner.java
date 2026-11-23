package com.album.last.order.followup;

import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.order.service.ReconciliationRequiredException;
import com.album.last.waitlist.service.WaitlistFulfillmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class DeferredClosePlanner {
    private final OrderFollowupTaskRepository tasks;
    private final OrderRepository orders;
    private final WaitlistFulfillmentService fulfillment;

    @Transactional
    public void plan(Long id) {
        var task = tasks.findByIdForUpdate(id).orElse(null);
        if (task == null || !Boolean.TRUE.equals(task.getPlanningPending())
                || Boolean.TRUE.equals(task.getReviewRequired()) || task.getNextRetryAt().isAfter(LocalDateTime.now())) return;
        if (tasks.existsByTargetOrderIdAndRedisDoneFalse(task.getSourceOrderId())) return;
        var order = orders.findById(task.getSourceOrderId())
                .orElseThrow(() -> new ReconciliationRequiredException("Closed source order missing"));
        if (order.getStatus() != OrderStatus.CLOSED)
            throw new ReconciliationRequiredException("Source order is not closed");
        // Order closure was committed independently. This transaction only plans
        // the next offer and updates the durable handoff task atomically.
        fulfillment.fulfillAfterOrderClosed(order, LocalDateTime.now());
    }
}
