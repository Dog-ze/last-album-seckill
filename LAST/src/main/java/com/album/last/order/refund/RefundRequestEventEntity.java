package com.album.last.order.refund;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "refund_request_event",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_refund_request_event_key",
                columnNames = {"refund_request_id", "event_key"}
        )
)
public class RefundRequestEventEntity {

    public enum EventType {
        SUBMITTED,
        MERCHANT_APPROVED,
        MERCHANT_REJECTED,
        APPEALED,
        PLATFORM_APPROVED,
        PLATFORM_REJECTED,
        APPEAL_EXPIRED,
        REMINDER_SENT,
        MERCHANT_TIMEOUT_ESCALATED,
        REFUNDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refund_request_id", nullable = false, updatable = false)
    private Long refundRequestId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "event_type", nullable = false, updatable = false, length = 32)
    private EventType eventType;

    @Column(name = "event_key", nullable = false, updatable = false, length = 100)
    private String eventKey;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "actor_type", nullable = false, updatable = false, length = 16)
    private RefundActorType actorType;

    @Column(name = "actor_user_id", updatable = false)
    private Long actorUserId;

    @Column(updatable = false, length = 500)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
