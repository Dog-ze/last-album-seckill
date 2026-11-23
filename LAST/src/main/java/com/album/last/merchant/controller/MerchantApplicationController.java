package com.album.last.merchant.controller;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.common.ApiResponse;
import com.album.last.merchant.MerchantService;
import com.album.last.merchant.dto.MerchantApplicationRequest;
import com.album.last.merchant.vo.MerchantResponse;
import com.album.last.notification.vo.NotificationResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/merchant-applications")
@AllArgsConstructor
public class MerchantApplicationController {

    private final MerchantService merchantService;
    private final TokenService tokenService;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<MerchantResponse>> getMyApplication(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        MerchantResponse response = merchantService
                .getMyApplication(loginUser);

        return ResponseEntity.ok(ApiResponse.success(response));
    }

    /**
     * 查询“审核通过、等待确认启用”的站内通知。
     */
    @GetMapping("/activation-notice")
    public ResponseEntity<ApiResponse<NotificationResponse>> getActivationNotice(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                merchantService.getActivationNotice(loginUser)
        ));
    }

    /**
     * 商家确认启用。执行成功后立即删除当前 Redis Token，要求重新登录。
     */
    @PostMapping("/activate")
    public ResponseEntity<ApiResponse<Void>> activate(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
            String authorization
    ) {
        merchantService.activate(loginUser);

        String token = tokenService.extractToken(authorization);
        tokenService.deleteToken(token);

        return ResponseEntity.ok(ApiResponse.success(
                "商家账号已启用，请重新登录",
                null
        ));
    }

    @PutMapping("/me")
    public ResponseEntity<ApiResponse<MerchantResponse>> resubmit(
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody MerchantApplicationRequest request
    ) {
        MerchantResponse response = merchantService
                .resubmit(loginUser, request);

        return ResponseEntity.ok(ApiResponse.success("重新提交成功", response));
    }
}
