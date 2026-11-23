package com.album.last.waitlist;

/**
 * 候补资格状态。
 */
public enum WaitlistStatus {

    // 正在候补队列中
    WAITING,

    // 已获得购买资格，等待付款
    OFFERED,

    // 已付款，候补兑现完成
    FULFILLED,

    // 获得资格后未在规定时间付款
    EXPIRED,

    // 用户主动退出候补
    CANCELLED,

    // 候补订单付款后又退款
    REFUNDED
}