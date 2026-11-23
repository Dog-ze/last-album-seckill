package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.service.OrderCancellationService;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fan/orders")
@AllArgsConstructor
public class OrderCancellationController {

    private final OrderCancellationService orderCancellationService;

    /**
     * 取消当前用户的待付款订单。
     */
    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<ApiResponse<Void>> cancelPendingOrder(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long orderId
    ) {
        orderCancellationService.cancelPendingOrder(loginUser, orderId);

        return ResponseEntity.ok(
                ApiResponse.success("订单已取消", null)
        );
    }
}