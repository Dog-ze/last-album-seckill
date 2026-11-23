package com.album.last.support;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 订单客服聊天消息。
 */
@Getter
@Setter
@Entity
@Table(
        name = "support_message",
        indexes = {
                @Index(
                        name = "idx_support_message_conversation",
                        columnList = "conversation_id, id"
                )
        }
)
public class SupportMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 消息所属的客服会话。
     */
    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    /**
     * 发送消息的用户 ID。
     */
    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    /**
     * 发送者身份：FAN 或 MERCHANT。
     */
    @Column(name = "sender_role", nullable = false, length = 20)
    private String senderRole;

    /**
     * 消息内容。
     */
    @Column(name = "content", nullable = false, length = 1000)
    private String content;

    /**
     * 接收方是否已读。
     *
     * 一条客服消息只有一个接收方：
     * 粉丝消息由商家读取，商家消息由粉丝读取。
     */
    @Column(name = "is_read", nullable = false)
    private boolean read;

    /**
     * 消息发送时间。
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void beforeCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}