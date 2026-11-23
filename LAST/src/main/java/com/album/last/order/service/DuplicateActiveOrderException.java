package com.album.last.order.service;

/** 独立处理重复建单，避免普通失败补偿误删原订单的购买资格。 */
public class DuplicateActiveOrderException extends IllegalStateException {
    public static final String FAILURE_REASON = "你已有有效订单，本次重复请求已取消";
    public DuplicateActiveOrderException() {
        super("你已有待付款或已付款订单，不能重复下单");
    }

    public DuplicateActiveOrderException(Throwable cause) {
        super("你已有待付款或已付款订单，不能重复下单", cause);
    }
}
