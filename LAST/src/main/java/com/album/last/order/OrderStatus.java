package com.album.last.order;

public enum OrderStatus {

    // 抢购或候补成功，等待用户付款
    PENDING_PAYMENT,

    // 已付款
    PAID,

    // 未付款超时或系统关闭
    CLOSED,

    // 已付款订单已退款
    REFUNDED
}