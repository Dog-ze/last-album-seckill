package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.service.FanOrderService;
import com.album.last.order.vo.OrderResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/fan/orders")
@AllArgsConstructor
public class FanOrderController {

    private final FanOrderService fanOrderService;

    /**
     * 查询当前登录粉丝自己的全部订单。
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<OrderResponse>>> getMyOrders(
            @AuthenticationPrincipal LoginUser loginUser,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int size,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "") String status
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        fanOrderService.getMyOrders(loginUser, page, size, status)
                )
        );
    }

    /**
     * 模拟付款。
     */
    @PostMapping("/{orderId}/pay")
    public ResponseEntity<ApiResponse<OrderResponse>> pay(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long orderId
    ) {
        OrderResponse response = fanOrderService.pay(loginUser, orderId);

        return ResponseEntity.ok(
                ApiResponse.success("付款成功", response)
        );
    }
}