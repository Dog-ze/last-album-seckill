package com.album.last.activity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "activity")
// 仅更新本次实际修改的字段，避免其他活动操作覆盖刚更新的维护状态。
@DynamicUpdate
public class ActivityEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 活动属于哪个商家
    @Column(nullable = false)
    private Long merchantId;

    // 使用哪张已审核通过的专辑
    @Column(nullable = false)
    private Long albumId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    // 发布时确定的总库存，后续不允许临时增加
    @Column(nullable = false)
    private Integer totalStock;

    // MySQL 中保存当前可用库存的初始值；真正抢购时以 Redis 为准
    @Column(nullable = false)
    private Integer availableStock;

    // 每个粉丝最多购买数量，第一版通常设为 1
    @Column(nullable = false)
    private Integer purchaseLimit;

    // 付款倒计时，单位：分钟
    @Column(nullable = false)
    private Integer paymentTimeoutMinutes;

    @Column
    private LocalDateTime saleStartTime;

    @Column
    private LocalDateTime saleEndTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ActivityStatus status;

    @Column(length = 500)
    private String rejectReason;

    private LocalDateTime reviewedAt;

    private LocalDateTime publishedAt;

    // 独立于发布状态的维护开关，不修改库存和已有订单。
    @Column(name = "maintenance_enabled", nullable = false,
            columnDefinition = "boolean default false")
    private boolean maintenanceEnabled = false;

    @Column(name = "maintenance_reason", length = 500)
    private String maintenanceReason;

    @Column(name = "maintenance_updated_at")
    private LocalDateTime maintenanceUpdatedAt;

    @Column(name = "maintenance_updated_by")
    private Long maintenanceUpdatedBy;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void beforeCreate() {
        LocalDateTime now = LocalDateTime.now();

        if (status == null) {
            status = ActivityStatus.DRAFT;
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
