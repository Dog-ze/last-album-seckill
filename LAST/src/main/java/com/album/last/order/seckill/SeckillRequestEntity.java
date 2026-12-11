package com.album.last.order.seckill;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "seckill_request",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_seckill_request_request_id",
                        columnNames = "request_id"
                )
        },
        indexes = {
                @Index(
                        name = "idx_seckill_request_status",
                        columnList = "status, updated_at"
                )
        }
)
public class SeckillRequestEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 返回给前端，用于后续查询异步抢购结果
    @Column(name = "request_id", nullable = false, length = 40)
    private String requestId;

    @Column(name = "activity_id", nullable = false)
    private Long activityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SeckillRequestStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_type", length = 20, columnDefinition = "varchar(20)")
    private SeckillCompensationType compensationType;

    // Null/false identifies requests created before durable reservation was introduced.
    @Column(name = "reservation_tracked")
    private Boolean reservationTracked;

    @Column(name = "reservation_confirmed")
    private Boolean reservationConfirmed;

    @Column(name = "recovery_attempts")
    private Integer recoveryAttempts;
    @Column(name = "recovery_after")
    private java.time.LocalDateTime recoveryAfter;
    @Column(name = "review_required")
    private Boolean reviewRequired;
    @Column(name = "recovery_error", length = 1000)
    private String recoveryError;

    public boolean recoveryPaused() {
        return Boolean.TRUE.equals(reviewRequired) || (recoveryAfter != null && recoveryAfter.isAfter(LocalDateTime.now()));
    }

    public boolean usesTrackedReservation() {
        return Boolean.TRUE.equals(reservationTracked);
    }

    public boolean hasConfirmedReservation() {
        return Boolean.TRUE.equals(reservationConfirmed);
    }

    public boolean isTerminal() {
        return status == SeckillRequestStatus.SUCCESS || status == SeckillRequestStatus.FAILED;
    }

    public void requireNoOrder() {
        if (orderId != null) throw new IllegalStateException("Request already references an order");
    }

    public void validateMessage(com.album.last.order.seckill.message.SeckillMessage message) {
        message.validate();
        if (!java.util.Objects.equals(requestId, message.requestId())
                || !java.util.Objects.equals(activityId, message.activityId())
                || !java.util.Objects.equals(userId, message.userId()))
            throw new IllegalStateException("Message does not match persisted request");
    }

    public com.album.last.order.seckill.message.SeckillMessage toMessage() {
        return new com.album.last.order.seckill.message.SeckillMessage(requestId, activityId, userId);
    }

    public SeckillCompensationType requireCompensationType() {
        if (status != SeckillRequestStatus.COMPENSATING)
            throw new IllegalStateException("Request is not compensating");
        if (compensationType == null && com.album.last.order.service.DuplicateActiveOrderException.FAILURE_REASON.equals(failureReason))
            compensationType = SeckillCompensationType.DUPLICATE;
        if (compensationType == null) throw new IllegalStateException("Unknown legacy compensation; reconciliation required");
        return compensationType;
    }

    // 成功建单后回填对应订单 ID
    @Column(name = "order_id")
    private Long orderId;

    // 失败原因，例如“库存不足”“活动未开始”
    @Column(name = "failure_reason", length = 200)
    private String failureReason;

    @Column(name = "marker_expiry_processed_at")
    private LocalDateTime markerExpiryProcessedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void beforeCreate() {
        LocalDateTime now = LocalDateTime.now();

        if (status == null) {
            status = SeckillRequestStatus.PROCESSING;
        }

        if (createdAt == null) {
            createdAt = now;
        }

        updatedAt = now;
    }

    @PreUpdate
    public void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
