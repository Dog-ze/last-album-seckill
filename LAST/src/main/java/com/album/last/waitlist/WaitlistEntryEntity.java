package com.album.last.waitlist;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
        name = "waitlist_entry",
        indexes = {
                @Index(
                        name = "idx_waitlist_activity_status_joined",
                        columnList = "activity_id, status, joined_at"
                ),
                @Index(
                        name = "idx_waitlist_user_joined",
                        columnList = "user_id, joined_at"
                )
        }
)
public class WaitlistEntryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "activity_id", nullable = false)
    private Long activityId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private WaitlistStatus status;

    /**
     * 候补加入时间，也是先到先得的排序依据。
     */
    @Column(name = "joined_at", nullable = false, updatable = false)
    private LocalDateTime joinedAt;

    /**
     * 获得购买资格的时间。
     */
    @Column(name = "offered_at")
    private LocalDateTime offeredAt;

    /**
     * 候补兑现后创建的订单 ID。
     */
    @Column(name = "order_id")
    private Long orderId;

    private LocalDateTime fulfilledAt;

    private LocalDateTime expiredAt;

    private LocalDateTime cancelledAt;

    @PrePersist
    public void beforeCreate() {
        if (status == null) {
            status = WaitlistStatus.WAITING;
        }

        if (joinedAt == null) {
            joinedAt = LocalDateTime.now();
        }
    }
}
