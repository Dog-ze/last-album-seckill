package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.seckill.*;
import com.album.last.order.followup.*;
import com.album.last.order.timeout.*;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.*;

/** Inspection and guarded retry only: never changes stock or declares success. */
@RestController @RequestMapping("/api/admin/recovery") @RequiredArgsConstructor @Slf4j
public class RecoveryAdminController {
    private final com.album.last.order.service.ReviewedRequestClosureService closure;
    private final EntityManager em;
    private final SeckillRequestRepository requests;
    private final OrderFollowupTaskRepository tasks;
    private final TimeoutDispatchRepository dispatches;
    public record RetryReason(@NotBlank @Size(max = 200) String reason) {}

    @GetMapping @Transactional(readOnly = true)
    public ApiResponse<Map<String, Object>> inspect(@RequestParam(defaultValue = "0") int page) {
        if (page < 0 || page > 100000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "页码无效");
        return ApiResponse.success(Map.of(
            "requests", em.createQuery("select r from SeckillRequestEntity r where r.reviewRequired = true order by r.id", SeckillRequestEntity.class).setFirstResult(page * 50).setMaxResults(50).getResultList(),
            "followups", em.createQuery("select t from OrderFollowupTask t where t.reviewRequired = true order by t.id", OrderFollowupTask.class).setFirstResult(page * 50).setMaxResults(50).getResultList(),
            "dispatches", em.createQuery("select t from TimeoutDispatch t where t.reviewRequired = true order by t.orderId", TimeoutDispatch.class).setFirstResult(page * 50).setMaxResults(50).getResultList()));
    }
    @PostMapping("/requests/{requestId}/close")
    public ApiResponse<Void> closeRequest(@PathVariable String requestId, @Valid @RequestBody RetryReason reason, @AuthenticationPrincipal LoginUser admin) {
        closure.close(requestId, admin.getId(), reason.reason());
        return ApiResponse.success("已核对结案，关闭维护后可重新购买", null);
    }
    @PostMapping("/activities/{activityId}/close")
    public ApiResponse<Map<String, Object>> closeActivity(@PathVariable Long activityId,
            @Valid @RequestBody RetryReason reason, @AuthenticationPrincipal LoginUser admin) {
        int count = closure.closeActivity(activityId, admin.getId(), reason.reason());
        return ApiResponse.success("本活动已核对结案，共处理" + count + "条请求，关闭维护后可重新购买",
                Map.of("activityId", activityId, "closedRequests", count));
    }
    @PostMapping("/requests/{requestId}/retry") @Transactional
    public ApiResponse<Void> retryRequest(@PathVariable String requestId, @Valid @RequestBody RetryReason reason, @AuthenticationPrincipal LoginUser admin) {
        var r = requests.findByRequestIdForUpdate(requestId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (r.isTerminal() || !Boolean.TRUE.equals(r.getReviewRequired())) throw new ResponseStatusException(HttpStatus.CONFLICT, "请求无需人工重试");
        r.setReviewRequired(false); r.setRecoveryAttempts(0); r.setRecoveryAfter(LocalDateTime.now());
        log.warn("Recovery retry authorized: kind=request id={} adminId={} reason={}", requestId, admin.getId(), reason.reason());
        return ApiResponse.success("已安排重新核对并重试", null);
    }
    @PostMapping("/followups/{id}/retry") @Transactional
    public ApiResponse<Void> retryTask(@PathVariable Long id, @Valid @RequestBody RetryReason reason, @AuthenticationPrincipal LoginUser admin) {
        var t = tasks.findByIdForUpdate(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (t.isCompleted() || !Boolean.TRUE.equals(t.getReviewRequired())) throw new ResponseStatusException(HttpStatus.CONFLICT, "任务无需人工重试");
        t.setReviewRequired(false); t.setRetryCount(0); t.setNextRetryAt(LocalDateTime.now());
        log.warn("Recovery retry authorized: kind=followup id={} adminId={} reason={}", id, admin.getId(), reason.reason());
        return ApiResponse.success("已安排重试，库存仍须通过原有校验", null);
    }
    @PostMapping("/dispatches/{id}/retry") @Transactional
    public ApiResponse<Void> retryDispatch(@PathVariable Long id, @Valid @RequestBody RetryReason reason, @AuthenticationPrincipal LoginUser admin) {
        var t = dispatches.lock(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (t.isCompleted() || !t.isReviewRequired()) throw new ResponseStatusException(HttpStatus.CONFLICT, "消息无需人工重试");
        t.setReviewRequired(false); t.setAttempts(0); t.setNextAttemptAt(LocalDateTime.now());
        log.warn("Recovery retry authorized: kind=dispatch id={} adminId={} reason={}", id, admin.getId(), reason.reason());
        return ApiResponse.success("已安排重发", null);
    }
}
