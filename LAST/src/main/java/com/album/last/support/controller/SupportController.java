package com.album.last.support.controller;

import com.album.last.auth.LoginUser;
import com.album.last.common.ApiResponse;
import com.album.last.support.service.SupportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/support")
@AllArgsConstructor
public class SupportController {

    private final SupportService supportService;

    @PostMapping("/orders/unread-counts")
    public ResponseEntity<ApiResponse<Map<Long, Long>>> getOrderUnreadCounts(
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody OrderUnreadCountsRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                supportService.getUnreadCountsByOrder(loginUser, request.orderIds())));
    }

    public record OrderUnreadCountsRequest(
            @NotNull @Size(max = 50) List<@NotNull @Positive Long> orderIds
    ) {}

    /**
     * 粉丝针对自己的订单创建客服会话。
     */
    @PostMapping("/orders/{orderId}/conversation")
    public ResponseEntity<ApiResponse<SupportService.ConversationResponse>>
    createConversation(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long orderId
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        "会话获取成功",
                        supportService.createConversation(
                                loginUser,
                                orderId
                        )
                )
        );
    }

    /**
     * 粉丝查询自己的客服会话。
     */
    @GetMapping("/conversations/mine")
    public ResponseEntity<ApiResponse<
            SupportService.PageResponse<
                    SupportService.ConversationResponse
                    >
            >> getMyConversations(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        supportService.getMyConversations(
                                loginUser,
                                page,
                                size
                        )
                )
        );
    }

    /**
     * 商家查询自己订单的客服会话。
     */
    @GetMapping("/conversations/merchant")
    public ResponseEntity<ApiResponse<
            SupportService.PageResponse<
                    SupportService.ConversationResponse
                    >
            >> getMerchantConversations(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        supportService.getMerchantConversations(
                                loginUser,
                                page,
                                size
                        )
                )
        );
    }

    /**
     * 查询聊天消息。
     */
    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<ApiResponse<
            SupportService.PageResponse<
                    SupportService.MessageResponse
                    >
            >> getMessages(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long conversationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        supportService.getMessages(
                                loginUser,
                                conversationId,
                                page,
                                size
                        )
                )
        );
    }

    /**
     * 发送聊天消息。
     */
    @PostMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<ApiResponse<SupportService.MessageResponse>>
    sendMessage(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long conversationId,
            @jakarta.validation.Valid @RequestBody SendMessageRequest request
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        "发送成功",
                        supportService.sendMessage(
                                loginUser,
                                conversationId,
                                request.content()
                        )
                )
        );
    }

    /**
     * 查询当前用户的客服未读消息总数。
     *
     * 粉丝和商家使用同一个接口，后端根据登录身份区分。
     */
    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<SupportService.UnreadCountResponse>>
    getUnreadCount(
            @AuthenticationPrincipal LoginUser loginUser
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        supportService.getUnreadCount(loginUser)
                )
        );
    }

    @GetMapping("/merchant-messages")
    public ResponseEntity<ApiResponse<SupportService.PageResponse<SupportService.MerchantMessageResponse>>>
    getMerchantMessages(@AuthenticationPrincipal LoginUser loginUser,
                        @RequestParam(defaultValue = "false") boolean unreadOnly,
                        @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success(
                supportService.getMerchantMessages(loginUser, unreadOnly, page, size)));
    }

    /**
     * 将当前会话中已经看到的消息标记为已读。
     */
    @PostMapping("/conversations/{conversationId}/read")
    public ResponseEntity<ApiResponse<SupportService.MarkReadResponse>>
    markMessagesAsRead(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long conversationId,
            @jakarta.validation.Valid @RequestBody MarkReadRequest request
    ) {
        return ResponseEntity.ok(
                ApiResponse.success(
                        "已标记为已读",
                        supportService.markMessagesAsRead(
                                loginUser,
                                conversationId,
                                request.lastMessageId()
                        )
                )
        );
    }

    /**
     * 发送客服消息的请求体。
     */
    public record SendMessageRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 1000) String content
    ) {
    }

    /**
     * 标记已读的请求体。
     */
    public record MarkReadRequest(
            Long lastMessageId
    ) {
    }
}
