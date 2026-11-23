package com.album.last.merchant.controller;

import com.album.last.merchant.MerchantService;
import com.album.last.common.ApiResponse;
import com.album.last.merchant.dto.MerchantOnboardingRequest;
import com.album.last.merchant.vo.MerchantResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/merchant-onboarding")
@AllArgsConstructor
public class MerchantOnboardingController {

    private final MerchantService merchantService;

    /**
     * 商家 PC 的“申请入驻”页面调用。
     * 这个接口不需要先登录。
     */
    @PostMapping("/apply")
    public ResponseEntity<ApiResponse<MerchantResponse>> apply(
            @Valid @RequestBody MerchantOnboardingRequest request
    ) {
        MerchantResponse response = merchantService.apply(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success("商家申请提交成功", response));
    }
}
