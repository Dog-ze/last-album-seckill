package com.album.last.notification.realtime;

/**
 * 通知创建事件。
 *
 * 平台客服回复附带咨询会话 ID，其他通知只携带接收用户 ID。
 */
public record NotificationCreated(Long userId, Long platformConversationId) {
    public NotificationCreated(Long userId) {
        this(userId, null);
    }
}
