package com.album.last.order.timeout;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
/** Persist the intent with the order; send only after commit. */
@Service @RequiredArgsConstructor
public class OrderTimeoutMessagePublisher {
    private final TimeoutDispatchRepository dispatches;
    @Transactional(propagation = Propagation.MANDATORY)
    public void schedule(Long orderId) {
        TimeoutDispatch task = new TimeoutDispatch();
        task.setOrderId(orderId);
        dispatches.save(task);
    }
}
