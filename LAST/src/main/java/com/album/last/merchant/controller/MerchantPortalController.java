package com.album.last.merchant;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.merchant.vo.MerchantResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/merchant")
@AllArgsConstructor
public class MerchantPortalController {

    private final MerchantService merchantService;

    /**
     * 商家查看自己的资料。
     */
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<MerchantResponse>> getMyMerchant(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        MerchantResponse response = merchantService
                .getMyMerchant(loginUser);

        return ResponseEntity.ok(ApiResponse.success(response));
    }

    /**
     * 测试商家权限。
     */
    @GetMapping("/ping")
    public ResponseEntity<ApiResponse<Map<String, String>>> ping() {
        return ResponseEntity.ok(
                ApiResponse.success(Map.of("message", "商家接口访问成功"))
        );
    }
}
