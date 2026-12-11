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
        // Only timeout closures created pending planning tasks before causes were stored.
        OrderFollowupCause cause = task.getPlanningCause() == null
                ? OrderFollowupCause.PAYMENT_TIMEOUT : task.getPlanningCause();
        OrderStatus expected = cause == OrderFollowupCause.REFUNDED
                ? OrderStatus.REFUNDED : OrderStatus.CLOSED;
        if (order.getStatus() != expected) {
            throw new ReconciliationRequiredException("Order " + order.getId()
                    + " has status " + order.getStatus() + " for follow-up " + cause);
        }

        LocalDateTime now = LocalDateTime.now();
        switch (cause) {
            case PAYMENT_TIMEOUT -> fulfillment.fulfillAfterOrderClosed(order, now);
            case USER_CANCELLED -> fulfillment.fulfillAfterOrderCancelled(order, now);
            case REFUNDED -> fulfillment.fulfillAfterOrderRefunded(order, now);
        }
    }
}
