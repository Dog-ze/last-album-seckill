package com.album.last.album.platformsupport;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "platform_message",
        indexes = @Index(
                name = "idx_platform_message_conversation",
                columnList = "conversation_id, id"
        ),
        uniqueConstraints = @UniqueConstraint(
                name = "uk_platform_message_sender_client",
                columnNames = {"conversation_id", "sender_role", "sender_id", "client_message_id"}
        )
)
public class PlatformMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Column(name = "sender_id", nullable = false)
    private Long senderId;

    /**
     * MERCHANT：商家发送。
     * ADMIN：管理员发送。
     */
    @Column(name = "sender_role", nullable = false, length = 20)
    private String senderRole;

    @Column(name = "client_message_id", length = 32, updatable = false)
    private String clientMessageId;

    @Column(name = "content", nullable = false, length = 1000)
    private String content;

    /**
     * 是否被接收方已读。
     *
     * 多个管理员共同处理平台消息，因此管理员一方共享已读状态。
     */
    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void beforeCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
