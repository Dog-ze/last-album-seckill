package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.common.PageLimits;
import com.album.last.order.refund.AdminRefundReviewHistoryItem;
import com.album.last.order.refund.AdminRefundReviewItem;
import com.album.last.order.refund.RefundRequestRepository;
import com.album.last.order.service.AdminRefundReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/admin/refund-reviews")
@RequiredArgsConstructor
public class AdminRefundReviewController {
    private final RefundRequestRepository requests;
    private final AdminRefundReviewService reviews;

    @PostMapping("/{requestId}/approve")
    public ApiResponse<Void> approve(@AuthenticationPrincipal LoginUser admin, @PathVariable Long requestId) {
        reviews.approve(admin, requestId);
        return ApiResponse.success("已完成模拟退款", null);
    }

    @PostMapping("/{requestId}/reject")
    public ApiResponse<Void> reject(
            @AuthenticationPrincipal LoginUser admin,
            @PathVariable Long requestId,
            @RequestBody RejectRefundRequest body
    ) {
        reviews.reject(admin, requestId, body.reason());
        return ApiResponse.success("已拒绝退款申请", null);
    }

    public record RejectRefundRequest(String reason) {}

    @GetMapping
    public ApiResponse<RefundReviewPage> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        var result = requests.findPlatformReviewQueue(PageLimits.of(page, size).withSort(Sort.unsorted()));
        return ApiResponse.success(new RefundReviewPage(
                result.getContent(), result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/history")
    public ApiResponse<RefundReviewHistoryPage> history(
            @RequestParam(defaultValue = "") String orderNo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        String searchOrderNo = orderNo.strip();
        if (searchOrderNo.length() > 40) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "订单号最多 40 个字符");
        }

        var result = requests.findPlatformReviewHistory(
                searchOrderNo, PageLimits.of(page, size).withSort(Sort.unsorted())
        );
        return ApiResponse.success(new RefundReviewHistoryPage(
                result.getContent(), result.getTotalElements(), result.getTotalPages()
        ));
    }

    public record RefundReviewPage(List<AdminRefundReviewItem> items, long total, int totalPages) {}
    public record RefundReviewHistoryPage(List<AdminRefundReviewHistoryItem> items, long total, int totalPages) {}
}
