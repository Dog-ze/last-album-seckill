package com.album.last.notification.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.notification.service.FanNotificationService;
import com.album.last.notification.service.FanNotificationService.NotificationPage;
import com.album.last.notification.service.FanNotificationService.UnreadCount;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fan/notifications")
@RequiredArgsConstructor
public class FanNotificationController {

    private final FanNotificationService fanNotificationService;


    /**
     * 查询我的通知。
     *
     * 查询全部通知：
     * GET /api/fan/notifications?page=0&size=20
     *
     * 只查询未读通知：
     * GET /api/fan/notifications?unreadOnly=true&page=0&size=20
     */
    @GetMapping
    public ApiResponse<NotificationPage> listMyNotifications(
            @AuthenticationPrincipal LoginUser loginUser,

            @RequestParam(
                    name = "unreadOnly",
                    defaultValue = "false"
            )
            boolean unreadOnly,

            @RequestParam(
                    name = "page",
                    defaultValue = "0"
            )
            int page,

            @RequestParam(
                    name = "size",
                    defaultValue = "20"
            )
            int size
    ) {
        NotificationPage result = fanNotificationService
                .listMyNotifications(
                        loginUser,
                        unreadOnly,
                        page,
                        size
                );

        return ApiResponse.success(result);
    }

    /**
     * 查询未读通知数量。
     *
     * GET /api/fan/notifications/unread-count
     */
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> countMyUnreadNotifications(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        UnreadCount result = fanNotificationService
                .countMyUnreadNotifications(loginUser);

        return ApiResponse.success(result);
    }

    /**
     * 将一条通知标记为已读。
     *
     * POST /api/fan/notifications/{notificationId}/read
     */
    @PostMapping("/{notificationId}/read")
    public ApiResponse<Void> markMyNotificationRead(
            @AuthenticationPrincipal LoginUser loginUser,

            @PathVariable("notificationId")
            Long notificationId
    ) {
        fanNotificationService.markMyNotificationRead(
                loginUser,
                notificationId
        );

        return ApiResponse.success(
                "已标记为已读",
                null
        );
    }


    /**
     * 将全部通知标记为已读。
     *
     * POST /api/fan/notifications/read-all
     */
    @PostMapping("/read-all")
    public ApiResponse<Void> markAllRead(@AuthenticationPrincipal LoginUser loginUser) {
        fanNotificationService.markAllMessagesRead(loginUser);
        return ApiResponse.success("已全部标记为已读", null);
    }
}
