package com.album.last.order.seckill;

public enum SeckillRequestStatus {

    // Redis 已接受请求，正在异步创建订单
    PROCESSING,

    // 重复建单已拒绝，正在归还本次多余预占，期间不能重新参与
    COMPENSATING,

    // 已成功创建待付款订单
    SUCCESS,

    // 本次抢购未获得资格或处理失败
    FAILED
}