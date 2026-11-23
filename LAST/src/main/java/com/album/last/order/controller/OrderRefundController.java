package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.dto.OrderRefundRequest;
import com.album.last.order.service.OrderRefundService;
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

    private final OrderRefundService orderRefundService;

    @PostMapping("/{orderId}/refund")
    public ResponseEntity<ApiResponse<Void>> refund(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long orderId,
            @Valid @RequestBody OrderRefundRequest request
    ) {
        orderRefundService.refundPaidOrder(loginUser, orderId, request.getReason());

        return ResponseEntity.ok(ApiResponse.success("退款成功", null));
    }
}
