package com.album.last.order.refund;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "refund_request",
        indexes = {
                @Index(name = "idx_refund_request_order", columnList = "order_id, id"),
                @Index(name = "idx_refund_request_merchant", columnList = "merchant_id, status, id"),
                @Index(name = "idx_refund_request_expiry", columnList = "status, expire_at, id")
        }
)
public class RefundRequestEntity {

    // The MySQL upgrade script owns the generated active_order_id column.

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "fan_id", nullable = false, updatable = false)
    private Long fanId;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 32)
    private RefundRequestStatus status = RefundRequestStatus.PENDING_MERCHANT;

    @Column(nullable = false, updatable = false, length = 200)
    private String reason;

    @Column(name = "decision_reason", length = 500)
    private String decisionReason;

    @Column(name = "applied_at", nullable = false, updatable = false)
    private LocalDateTime appliedAt;

    @Column(name = "remind_after", nullable = false, updatable = false)
    private LocalDateTime remindAfter;

    @Column(name = "reminded_at")
    private LocalDateTime remindedAt;

    @Column(name = "expire_at", nullable = false, updatable = false)
    private LocalDateTime expireAt;

    @Column(name = "review_until")
    private LocalDateTime reviewUntil;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "decided_by_type", length = 16)
    private RefundActorType decidedByType;

    @Column(name = "decided_by_user_id")
    private Long decidedByUserId;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
}
