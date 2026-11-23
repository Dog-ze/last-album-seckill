package com.album.last.activity.controller;

import com.album.last.activity.service.ActivityRepairPlanService;
import com.album.last.activity.service.ActivityRepairPlanService.RepairPlan;
import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/activities")
@RequiredArgsConstructor
public class AdminActivityRepairPlanController {
    private final ActivityRepairPlanService repairPlanService;

    @GetMapping("/{activityId}/repair-plan")
    public ResponseEntity<ApiResponse<RepairPlan>> generate(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable("activityId") Long activityId) {
        RepairPlan plan = repairPlanService.generate(loginUser, activityId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success("已生成只读修复方案，尚未修改任何数据", plan));
    }
}
