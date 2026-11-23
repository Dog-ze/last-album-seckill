package com.album.last.notification.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.notification.service.FanNotificationService;
import com.album.last.notification.service.FanNotificationService.ReadAllResult;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fan/messages")
@RequiredArgsConstructor
public class FanMessageReadController {

    private final FanNotificationService fanNotificationService;

    /**
     * 将系统通知和商家客服消息全部标记为已读。
     *
     * POST /api/fan/messages/read-all
     */
    @PostMapping("/read-all")
    public ApiResponse<ReadAllResult> markAllMessagesRead(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        ReadAllResult result =
                fanNotificationService.markAllMessagesRead(
                        loginUser
                );

        return ApiResponse.success(
                "已全部标记为已读",
                result
        );
    }
}
