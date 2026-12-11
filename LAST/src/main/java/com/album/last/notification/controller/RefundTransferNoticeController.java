package com.album.last.notification.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.notification.NotificationRepository;
import com.album.last.notification.NotificationType;
import com.album.last.notification.vo.NotificationResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class RefundTransferNoticeController {
    private final NotificationRepository notifications;

    @GetMapping({"/api/admin/refund-transfer-notices", "/api/merchant/refund-transfer-notices"})
    public ApiResponse<Notices> list(@AuthenticationPrincipal LoginUser user,
                                     @RequestParam(defaultValue = "0") int page) {
        var notices = notifications.findByUserIdAndTypeOrderByIdDesc(user.getId(),
                NotificationType.REFUND_TRANSFER, PageRequest.of(Math.max(0, page), 10));
        return ApiResponse.success(new Notices(notices.map(NotificationResponse::from).getContent(), notices.hasNext()));
    }

    public record Notices(List<NotificationResponse> items, boolean hasMore) {}
}
