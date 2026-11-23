package com.album.last.support.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.support.service.MerchantSupportOrderService;
import com.album.last.support.service.MerchantSupportOrderService.SupportOrderResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/merchant/support")
@AllArgsConstructor
public class MerchantSupportOrderController {

    private final MerchantSupportOrderService merchantSupportOrderService;

    /**
     * 查看客服会话对应的订单基本信息。
     *
     * GET /api/merchant/support/conversations/{conversationId}/order
     */
    @GetMapping("/conversations/{conversationId}/order")
    public ResponseEntity<ApiResponse<SupportOrderResponse>> getConversationOrder(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long conversationId
    ) {
        SupportOrderResponse response =
                merchantSupportOrderService.getConversationOrder(
                        loginUser,
                        conversationId
                );

        return ResponseEntity.ok(
                ApiResponse.success(response)
        );
    }
}