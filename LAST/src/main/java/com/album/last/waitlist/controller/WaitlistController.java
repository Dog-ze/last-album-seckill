package com.album.last.waitlist.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.waitlist.WaitlistService;
import com.album.last.waitlist.vo.WaitlistResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
@AllArgsConstructor
public class WaitlistController {

    private final WaitlistService waitlistService;

    /**
     * 加入某个活动的候补队列。
     */
    @PostMapping("/activities/{activityId}/waitlist")
    public ResponseEntity<ApiResponse<WaitlistResponse>> join(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId
    ) {
        WaitlistResponse response = waitlistService.join(
                loginUser,
                activityId
        );

        return ResponseEntity.ok(
                ApiResponse.success("已加入候补", response)
        );
    }

    /**
     * 查询当前粉丝自己的候补记录。
     */
    @GetMapping("/waitlist/me")
    public ResponseEntity<ApiResponse<List<WaitlistResponse>>> getMyWaitlist(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        waitlistService.getMyWaitlist(loginUser)
                )
        );
    }

    /**
     * 主动退出某场活动的候补。
     */
    @DeleteMapping("/activities/{activityId}/waitlist")
    public ResponseEntity<ApiResponse<WaitlistResponse>> leave(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long activityId
    ) {
        WaitlistResponse response = waitlistService.leave(
                loginUser,
                activityId
        );

        return ResponseEntity.ok(
                ApiResponse.success("已退出候补", response)
        );
    }
}