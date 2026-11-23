package com.album.last.activity.controller;

import com.album.last.activity.service.ActivityMaintenanceService;
import com.album.last.activity.service.ActivityMaintenanceService.MaintenanceResponse;
import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/activities")
@RequiredArgsConstructor
public class AdminActivityMaintenanceController {

    private final ActivityMaintenanceService maintenanceService;

    @GetMapping("/{activityId}/maintenance")
    public ApiResponse<MaintenanceResponse> get(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable("activityId") Long activityId) {
        return ApiResponse.success(maintenanceService.get(loginUser, activityId));
    }

    @PostMapping("/{activityId}/maintenance")
    public ApiResponse<MaintenanceResponse> update(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable("activityId") Long activityId,
            @Valid @RequestBody MaintenanceRequest request) {
        MaintenanceResponse response = maintenanceService.update(
                loginUser, activityId, request.enabled(), request.reason());
        return ApiResponse.success(request.enabled()
                ? "已开启维护，暂停新抢购和加入候补"
                : "已关闭维护，参与资格仍按活动原有规则判断", response);
    }

    public record MaintenanceRequest(
            @NotNull(message = "请选择是否开启维护") Boolean enabled,
            @Size(max = 500, message = "维护原因不能超过500字") String reason) {
    }
}
