package com.album.last.notification;

public enum NotificationType {

    /** 商家申请已通过，等待商家确认启用。 */
    MERCHANT_ACTIVATION,

    /** 候补用户已获得付款资格。 */
    WAITLIST_OFFERED,

    /** 模拟付款成功。 */
    PAYMENT_SUCCESS,

    /** 付款截止时间即将到来。 */
    PAYMENT_REMINDER,

    /** 退款催办通知。 */
    REFUND_REMINDER,

    REFUND_TRANSFER,

    /** 退款审核结果。 */
    REFUND_REVIEW_RESULT
}
