package com.album.last.order.vo;

import com.album.last.order.OrderStatus;
import com.album.last.order.refund.RefundRequestResponse;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 粉丝端订单展示对象。
 */
@Getter
@AllArgsConstructor
public class OrderResponse {

    private Long id;

    private String orderNo;

    private Long activityId;

    private Long albumId;

    private String albumName;

    private String artistName;

    private String coverUrl;

    private BigDecimal totalAmount;

    private OrderStatus status;

    private LocalDateTime paymentDeadline;

    private LocalDateTime paidAt;

    private LocalDateTime refundedAt;

    private LocalDateTime createdAt;

    private LocalDateTime saleStartTime;

    private LocalDateTime refundDeadline;

    /**
     * true 代表已超过付款截止时间，但订单尚未被定时任务关闭。
     */
    private boolean paymentExpired;

    /**
     * true 代表当前订单允许点击“确认付款”。
     */
    private boolean canPay;

    /**
     * true 代表订单已付款、处于退款窗口内且没有有效退款申请。
     */
    private boolean canRefund;

    private RefundRequestResponse refundRequest;
}
