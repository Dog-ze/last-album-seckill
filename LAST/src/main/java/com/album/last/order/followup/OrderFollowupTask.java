package com.album.last.order.followup;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.LocalDateTime;

@Entity
@Table(name = "order_followup_task")
@Getter
@Setter
public class OrderFollowupTask {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 关联的订单 ID
    @Column(name = "source_order_id", nullable = false, unique = true)
    private Long sourceOrderId;

    // 关联的目标订单 ID（如果有）
    @Column(name = "target_order_id", unique = true)
    private Long targetOrderId;
    @Column(name = "activity_id", nullable = false)
    private Long activityId;
    @Column(name = "from_user_id", nullable = false)
    private Long fromUserId;

    // 关联的目标用户 ID（如果有）
    @Column(name = "to_user_id")
    private Long toUserId;

    // 是否已将任务写入 Redis，避免重复写入
    @Column(name = "redis_done", nullable = false)
    private boolean redisDone;

    // 是否已将任务写入消息队列，避免重复写入
    @Column(name = "message_done", nullable = false)
    private boolean messageDone;

    // 是否已全部完成
    @Column(name = "completed", nullable = false)
    private boolean completed;

    // 已失败的尝试次数
    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    // 下次允许重试的时间
    @Column(name = "next_retry_at", nullable = false)
    private LocalDateTime nextRetryAt;
    @Column(name = "last_error", length = 1000)
    private String lastError;
    @Column(name = "marker_expiry_processed_at")
    private LocalDateTime markerExpiryProcessedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // Null means legacy tasks were already planned.
    @Column(name = "planning_pending")
    private Boolean planningPending;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "planning_cause", length = 32)
    private OrderFollowupCause planningCause;

    @Column(name = "review_required")
    private Boolean reviewRequired;

    @PrePersist
    public void beforeCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (nextRetryAt == null) nextRetryAt = now;
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
