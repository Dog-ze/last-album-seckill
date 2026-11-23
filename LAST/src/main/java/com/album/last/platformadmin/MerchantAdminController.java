package com.album.last.platformadmin;

import com.album.last.common.ApiResponse;
import com.album.last.merchant.MerchantService;
import com.album.last.merchant.MerchantStatus;
import com.album.last.merchant.vo.MerchantResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/merchant-applications")
@AllArgsConstructor
public class MerchantAdminController {

    private final MerchantService merchantService;

    /**
     * 查看商家申请列表
     * @param status
     * @return
     */
    @GetMapping("/count")
    public ApiResponse<Long> count(@RequestParam(defaultValue = "PENDING_REVIEW") MerchantStatus status) {
        return ApiResponse.success(merchantService.countByStatus(status));
    }
    @GetMapping
    public ResponseEntity<ApiResponse<List<MerchantResponse>>> list(
            @RequestParam(defaultValue = "PENDING_REVIEW")
            MerchantStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                merchantService.listByStatus(status, page, size)
        ));
    }

    /**
     * 审核通过
     * @param merchantId
     * @return
     */
    @PostMapping("/{merchantId}/approve")
    public ResponseEntity<ApiResponse<MerchantResponse>> approve(
            @PathVariable Long merchantId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "审核通过",
                merchantService.approve(merchantId)
        ));
    }

    /**
     * 驳回申请
     * @param merchantId
     * @param request
     * @return
     */
    @PostMapping("/{merchantId}/reject")
    public ResponseEntity<ApiResponse<MerchantResponse>> reject(
            @PathVariable Long merchantId,
            @Valid @RequestBody RejectMerchantRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "已驳回商家申请",
                merchantService.reject(merchantId, request.getReason())
        ));
    }
}
