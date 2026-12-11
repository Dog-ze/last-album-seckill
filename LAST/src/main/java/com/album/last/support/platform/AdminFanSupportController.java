package com.album.last.support.platform;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.support.platform.AdminFanSupportService.Conversation;
import com.album.last.support.platform.AdminFanSupportService.Message;
import com.album.last.support.platform.AdminFanSupportService.Slice;
import com.album.last.support.platform.AdminFanSupportService.UnreadCount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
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
@RequiredArgsConstructor
@RequestMapping("/api/admin/fan-support")
public class AdminFanSupportController {

    private final AdminFanSupportService support;

    /** 返回管理端“用户咨询”菜单红点所需的未读消息数。 */
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> unreadCount(@AuthenticationPrincipal LoginUser user) {
        return ApiResponse.success(support.unreadCount(user));
    }

    /** 按页返回管理端的用户咨询列表。 */
    @GetMapping("/conversations")
    public ApiResponse<Slice<Conversation>> list(
            @AuthenticationPrincipal LoginUser user,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.success(support.list(user, page, size));
    }

    /** 返回一个咨询会话的详情和处理状态。 */
    @GetMapping("/conversations/{id}")
    public ApiResponse<Conversation> get(
            @AuthenticationPrincipal LoginUser user, @PathVariable @Positive long id
    ) {
        return ApiResponse.success(support.get(user, id));
    }

    /** 查询会话中的消息，支持按消息编号加载更早的记录。 */
    @GetMapping("/conversations/{id}/messages")
    public ApiResponse<Slice<Message>> messages(
            @AuthenticationPrincipal LoginUser user,
            @PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long beforeId,
            @RequestParam(defaultValue = "30") int size
    ) {
        return ApiResponse.success(support.messages(user, id, beforeId, size));
    }

    /** 用当前登录的管理员身份接手待处理会话。 */
    @PostMapping("/conversations/{id}/claim")
    public ApiResponse<Void> claim(
            @AuthenticationPrincipal LoginUser user, @PathVariable @Positive long id
    ) {
        support.claim(user, id);
        return ApiResponse.success(null);
    }

    /** 将指定会话的已读进度更新到已展示的消息。 */
    @PostMapping("/conversations/{id}/read")
    public ApiResponse<Void> read(
            @AuthenticationPrincipal LoginUser user, @PathVariable @Positive long id,
            @RequestBody @Valid ReadMessage body
    ) {
        support.markRead(user, id, body.messageId());
        return ApiResponse.success(null);
    }

    /** 校验回复内容和重试编号，再将负责人的回复保存到会话。 */
    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<Message> reply(
            @AuthenticationPrincipal LoginUser user, @PathVariable @Positive long id,
            @RequestBody @Valid ReplyMessage body
    ) {
        return ApiResponse.success(support.reply(user, id, body.clientMessageId(), body.body()));
    }

    /** 由当前负责人退出人工处理，将会话交回 AI。旧地址沿用交还语义。 */
    @PostMapping({"/conversations/{id}/release", "/conversations/{id}/close"})
    public ApiResponse<Void> releaseToAi(
            @AuthenticationPrincipal LoginUser user, @PathVariable @Positive long id
    ) {
        support.releaseToAi(user, id);
        return ApiResponse.success(null);
    }

    public record ReadMessage(@NotNull @Positive Long messageId) {}

    public record ReplyMessage(
            @NotBlank @Pattern(regexp = "[a-fA-F0-9]{32}") String clientMessageId,
            @NotBlank @Size(max = 2000) String body
    ) {}
}

