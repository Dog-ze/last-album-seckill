package com.album.last.activity.controller;

import com.album.last.activity.service.ActivityService;
import com.album.last.activity.ActivityStatus;
import com.album.last.activity.dto.ActivityRejectRequest;
import com.album.last.activity.vo.ActivityResponse;
import com.album.last.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/activities")
@AllArgsConstructor
public class ActivityAdminController {

    private final ActivityService activityService;

    /**
     * 管理员查看所有活动，按创建时间升序排列。
     * @param status 活动状态，默认为 PENDING_REVIEW
     * @return 活动列表
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<ActivityResponse>>> list(
            @RequestParam(defaultValue = "PENDING_REVIEW")
            ActivityStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                activityService.listByStatus(status, page, size)
        ));
    }

    /**
     * 管理员批准活动。
     * @param activityId 活动ID
     * @return 活动信息
     */
    @PostMapping("/{activityId}/approve")
    public ResponseEntity<ApiResponse<ActivityResponse>> approve(
            @PathVariable Long activityId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "活动审核通过",
                activityService.approve(activityId)
        ));
    }

    /**
     * 管理员驳回活动。
     * @param activityId 活动ID
     * @param request 驳回原因
     * @return 活动信息
     */
    @PostMapping("/{activityId}/reject")
    public ResponseEntity<ApiResponse<ActivityResponse>> reject(
            @PathVariable Long activityId,
            @Valid @RequestBody ActivityRejectRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "活动审核已驳回",
                activityService.reject(activityId, request.getReason())
        ));
    }
}