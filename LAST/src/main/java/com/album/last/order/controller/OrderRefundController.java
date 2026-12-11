package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.dto.OrderRefundRequest;
import com.album.last.order.refund.RefundRequestResponse;
import com.album.last.order.service.RefundRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fan/orders")
@RequiredArgsConstructor
public class OrderRefundController {

    private final RefundRequestService refundRequestService;

    @PostMapping({"/{orderId}/refund-requests", "/{orderId}/refund"})
    public ResponseEntity<ApiResponse<RefundRequestResponse>> submitRefundRequest(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long orderId,
            @Valid @RequestBody OrderRefundRequest request
    ) {
        RefundRequestResponse response = refundRequestService.submit(loginUser, orderId, request.getReason());
        return ResponseEntity.ok(ApiResponse.success("退款申请已受理", response));
    }
}
