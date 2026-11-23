package com.album.last.order.service;

import com.album.last.order.seckill.SeckillRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class RequestRecoveryService {
    private final SeckillRequestRepository requests;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(String requestId, RuntimeException failure) {
        var request = requests.findByRequestIdForUpdate(requestId).orElse(null);
        if (request == null || request.isTerminal() || Boolean.TRUE.equals(request.getReviewRequired())) return;
        int count = request.getRecoveryAttempts() == null ? 1 : Math.min(1000, request.getRecoveryAttempts() + 1);
        request.setRecoveryAttempts(count);
        request.setRecoveryAfter(LocalDateTime.now().plusSeconds(Math.min(300, 5L << Math.min(count - 1, 6))));
        request.setReviewRequired(failure instanceof ReconciliationRequiredException || count >= 10);
        String detail = failure.getClass().getSimpleName() + ": " + failure.getMessage();
        request.setRecoveryError(detail.substring(0, Math.min(1000, detail.length())));
        log.error("Compensation failed: requestId={}, attempts={}, reviewRequired={}", requestId, count, request.getReviewRequired(), failure);
    }
}
