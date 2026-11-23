package com.album.last.order;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(
        name = "album_order",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_album_order_no",
                        columnNames = "order_no"
                )
        },
        indexes = {
                @Index(
                        name = "idx_album_order_user_created",
                        columnList = "user_id, created_at"
                ),
                @Index(
                        name = "idx_album_order_activity_status",
                        columnList = "activity_id, status"
                )
        }
)
public class OrderEntity {

    // 有效订单计算列和唯一索引由 sql/last-required-schema.sql 安装。
    // 不映射为可写字段，订单状态改变后由数据库自动释放/占用购买名额。

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 订单编号，后续抢购服务创建订单时生成
    @Column(name = "order_no", nullable = false, length = 40)
    private String orderNo;

    // 对应哪一场活动
    @Column(name = "activity_id", nullable = false)
    private Long activityId;

    // 下单粉丝
    @Column(name = "user_id", nullable = false)
    private Long userId;

    // 冗余保存商家和专辑，后续商家查订单时更方便
    @Column(name = "merchant_id", nullable = false)
    private Long merchantId;

    @Column(name = "album_id", nullable = false)
    private Long albumId;

    // 下单时的价格快照，不能跟着活动价格变化
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    // 第一版固定一场活动只能买 1 张，但字段先保留
    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderSource source;

    // 到这个时间还未付款，后续阶段四会关闭订单
    @Column(name = "payment_deadline", nullable = false)
    private LocalDateTime paymentDeadline;

    private LocalDateTime paidAt;

    // 每笔订单只发送一次付款截止提醒。
    @Column(name = "payment_reminder_sent_at")
    private LocalDateTime paymentReminderSentAt;

    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;

    @Column(name = "refund_reason", length = 200)
    private String refundReason;

    private LocalDateTime closedAt;

    @Column(length = 200)
    private String closeReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    public void beforeCreate() {
        LocalDateTime now = LocalDateTime.now();

        if (status == null) {
            status = OrderStatus.PENDING_PAYMENT;
        }

        if (source == null) {
            source = OrderSource.SECKILL;
        }

        if (quantity == null) {
            quantity = 1;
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
