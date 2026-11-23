package com.album.last.merchant;

public enum MerchantStatus {

    // 已提交入驻申请，管理员还没审核。
    PENDING_REVIEW,

    // 管理员审核通过，正常经营。
    ACTIVE,

    // 管理员审核驳回，需要修改资料后重新提交。
    REJECTED,

    // 原本是商家，但被平台暂停经营，例如违规。
    SUSPENDED,

    // 商家主动退出或平台永久关闭。
    CLOSED
}