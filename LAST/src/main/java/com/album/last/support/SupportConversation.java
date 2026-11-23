package com.album.last.support;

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

/**
 * 订单客服会话。
 *
 * 一笔订单对应一个会话。
 */
@Getter
@Setter
@Entity
@Table(
        name = "support_conversation",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_support_conversation_order",
                        columnNames = "order_id"
                )
        },
        indexes = {
                @Index(
                        name = "idx_support_conversation_fan",
                        columnList = "fan_id, created_at"
                )
        }
)
/**
 * 订单客服会话。
 *
 * 一笔订单对应一个会话。
 */
public class SupportConversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 关联的订单 ID。
     */
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    /**
     * 订单所属粉丝 ID。
     */
    @Column(name = "fan_id", nullable = false)
    private Long fanId;

    /**
     * 创建时间。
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