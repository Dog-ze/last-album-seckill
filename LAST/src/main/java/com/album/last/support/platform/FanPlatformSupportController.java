package com.album.last.support.platform;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.order.service.RefundEscalationService.RefundAction;
import com.album.last.support.platform.FanPlatformSupportService.Conversation;
import com.album.last.support.platform.FanPlatformSupportService.ConversationListItem;
import com.album.last.support.platform.FanPlatformSupportService.Message;
import com.album.last.support.platform.FanPlatformSupportService.Slice;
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
@RequestMapping("/api/fan/platform-conversations")
public class FanPlatformSupportController {

    private final FanPlatformSupportService support;
    private final com.album.last.order.service.RefundEscalationService refunds;

    @GetMapping("/unread-count")
    public ApiResponse<FanPlatformSupportService.UnreadCount> unreadCount(
            @AuthenticationPrincipal LoginUser user
    ) {
        return ApiResponse.success(support.unreadCount(user));
    }

    @PostMapping("/{id}/refund-intervention")
    public ApiResponse<RefundAction> applyForIntervention(@AuthenticationPrincipal LoginUser user,
            @PathVariable Long id, @RequestParam(required = false) @Positive Long requestId) {
        var conversation = support.get(user, id);
        return ApiResponse.success("退款已转平台审核", refunds.apply(user.getId(), conversation.orderId(), requestId));
    }

    /**
     * 打开一个新的会话。
     * 如果当前订单已经有一个未关闭的会话，则返回该会话。
     * 否则创建一个新的会话。
     * @param user
     * @param body
     * @return
     */
    @PostMapping
    public ApiResponse<Conversation> open(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody OpenConversation body
    ) {
        return ApiResponse.success(support.open(user, body.orderId()));
    }

    /**
     * 查询当前用户的会话列表。
     * @param user
     * @param page
     * @param size
     * @return
     */
    @GetMapping
    public ApiResponse<Slice<ConversationListItem>> list(
            @AuthenticationPrincipal LoginUser user,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.success(support.list(user, page, size));
    }

    /**
     * 查询一个会话的详情。
     * @param user
     * @param id
     * @return
     */
    @GetMapping("/{id}")
    public ApiResponse<ConversationDetail> get(@AuthenticationPrincipal LoginUser user, @PathVariable Long id) {
        var conversation = support.get(user, id);
        return ApiResponse.success(new ConversationDetail(conversation.id(), conversation.orderId(),
                conversation.status(), conversation.updatedAt(), refunds.getAction(user.getId(), conversation.orderId())));
    }

    public record ConversationDetail(Long id, Long orderId, String status, java.time.LocalDateTime updatedAt,
                                     RefundAction refundAction) {}

    /**
     * 查询一个会话的消息列表。
     * @param user
     * @param id
     * @param beforeId
     * @param size
     * @return
     */
    @GetMapping("/{id}/messages")
    public ApiResponse<Slice<Message>> messages(
            @AuthenticationPrincipal LoginUser user, @PathVariable Long id,
            @RequestParam(required = false) @Positive Long beforeId,
            @RequestParam(defaultValue = "30") int size
    ) {
        return ApiResponse.success(support.messages(user, id, beforeId, size));
    }

    /**
     * 发送一条消息到会话。
     * @param user
     * @param id
     * @param body
     * @return
     */
    @PostMapping("/{id}/messages")
    public ApiResponse<Message> send(
            @AuthenticationPrincipal LoginUser user, @PathVariable Long id, @Valid @RequestBody SendMessage body
    ) {
        return ApiResponse.success(support.send(user, id, body.clientMessageId(), body.body()));
    }

    /**
     * 将一个会话转接给人工客服。
     * @param user
     * @param id
     * @return
     */
    @PostMapping("/{id}/handoff")
    public ApiResponse<Conversation> handoff(@AuthenticationPrincipal LoginUser user, @PathVariable Long id) {
        return ApiResponse.success(support.handoff(user, id));
    }

    /**
     * 将一个消息标记为已读。
     * @param user
     * @param id
     * @param body
     * @return
     */
    @PostMapping("/{id}/read")
    public ApiResponse<Void> markRead(
            @AuthenticationPrincipal LoginUser user, @PathVariable Long id, @Valid @RequestBody ReadMessage body
    ) {
        support.markRead(user, id, body.messageId());
        return ApiResponse.success(null);
    }

    public record OpenConversation(@Positive Long orderId) {}

    public record SendMessage(
            @NotBlank @Pattern(regexp = "[a-fA-F0-9]{32}") String clientMessageId,
            @NotBlank @Size(max = 2000) String body
    ) {}

    public record ReadMessage(@NotNull @Positive Long messageId) {}
}
