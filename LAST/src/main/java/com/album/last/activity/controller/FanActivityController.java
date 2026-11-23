package com.album.last.activity.controller;

import com.album.last.activity.service.FanActivityService;
import com.album.last.activity.vo.FanActivityDetailResponse;
import com.album.last.activity.vo.FanActivityStatusResponse;
import com.album.last.common.ApiResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activities")
@AllArgsConstructor
public class FanActivityController {

    private final FanActivityService fanActivityService;

    /**
     * 获取当前展示的活动。
     */
    @GetMapping("/current")
    public ResponseEntity<ApiResponse<FanActivityDetailResponse>> current() {
        return ResponseEntity.ok(
                ApiResponse.success(
                        fanActivityService.getCurrentActivity()
                )
        );
    }

    /**
     * 获取活动详情。
     */
    @GetMapping("/{activityId}")
    public ResponseEntity<ApiResponse<FanActivityDetailResponse>> detail(
            @PathVariable Long activityId
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        fanActivityService.getActivityDetail(activityId)
                )
        );
    }

    /**
     * 获取活动实时状态与剩余库存。
     */
    @GetMapping("/{activityId}/status")
    public ResponseEntity<ApiResponse<FanActivityStatusResponse>> status(
            @PathVariable Long activityId
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        fanActivityService.getActivityStatus(activityId)
                )
        );
    }
}