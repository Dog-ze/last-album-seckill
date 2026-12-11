package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.refund.MerchantRefundResponse;
import com.album.last.order.refund.RefundRequestStatus;
import com.album.last.order.service.MerchantRefundService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/merchant/refund-requests")
@RequiredArgsConstructor
public class MerchantRefundController {

    private final MerchantRefundService merchantRefundService;

    public record PendingReminderResponse(boolean hasPendingReminders) {}

    @GetMapping("/pending-reminder")
    public ApiResponse<PendingReminderResponse> pendingReminder(@AuthenticationPrincipal LoginUser loginUser) {
        return ApiResponse.success(new PendingReminderResponse(merchantRefundService.hasPendingReminders(loginUser)));
    }

    /**
     * 查询当前商户的退款请求列表。
     * @param loginUser
     * @param page
     * @param size
     * @param status
     * @return
     */
    @GetMapping
    public ApiResponse<MerchantRefundService.RefundPage> list(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) RefundRequestStatus status
    ) {
        return ApiResponse.success(merchantRefundService.list(loginUser, page, size, status));
    }

    /**
     * 商户审核退款请求。
     * @param loginUser
     * @param id
     * @param body
     * @return
     */
    @PostMapping("/{id}/decision")
    public ApiResponse<MerchantRefundResponse> decide(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long id,
            @Valid @RequestBody DecisionBody body
    ) {
        return ApiResponse.success("审核结果已保存",
                merchantRefundService.decide(loginUser, id, body.decision(), body.reason()));
    }

    public record DecisionBody(
            @NotNull(message = "请选择审核结果") MerchantRefundService.Decision decision,
            @Size(max = 500, message = "处理理由不能超过 500 个字符") String reason
    ) {}
}
