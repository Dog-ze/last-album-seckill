package com.album.last.activity.controller;

import com.album.last.activity.service.ActivityService;
import com.album.last.activity.dto.ActivitySaveRequest;
import com.album.last.activity.dto.ActivityPublishRequest;
import com.album.last.activity.vo.ActivityResponse;
import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/merchant/activities")
@AllArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    /**
     * 商家创建活动草稿。
     */
    @PostMapping
    public ResponseEntity<ApiResponse<ActivityResponse>> create(
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody ActivitySaveRequest request
    ) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        "活动草稿创建成功",
                        activityService.create(loginUser, request)
                ));
    }

    /**
     * 商家查看自己创建的活动列表。
     */
    @GetMapping
    public ResponseEntity<ApiResponse<List<ActivityResponse>>> listMyActivities(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                activityService.listMyActivities(loginUser, page, size)
        ));
    }

    /**
     * 商家更新活动草稿。
     */
    @PutMapping("/{activityId}")
    public ResponseEntity<ApiResponse<ActivityResponse>> update(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId,
            @Valid @RequestBody ActivitySaveRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "活动草稿修改成功",
                activityService.update(loginUser, activityId, request)
        ));
    }

    /**
     * 商家提交活动审核。
     */
    @PostMapping("/{activityId}/submit-review")
    public ResponseEntity<ApiResponse<ActivityResponse>> submitForReview(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "活动已提交审核",
                activityService.submitForReview(loginUser, activityId)
        ));
    }

    /**
     * 商家发布活动。
     */
    @PostMapping("/{activityId}/publish")
    public ResponseEntity<ApiResponse<ActivityResponse>> publish(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId,
            @Valid @RequestBody ActivityPublishRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "活动发布成功，库存已初始化",
                activityService.publish(loginUser, activityId, request)
        ));
    }
}
