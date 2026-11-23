package com.album.last.activity;

public enum ActivityStatus {

    // 商家刚创建，还可以编辑
    DRAFT,

    // 商家已提交给管理员审核
    PENDING_REVIEW,

    // 管理员审核通过，等待商家发布
    APPROVED,

    // 管理员驳回，商家可修改后重新提交
    REJECTED,

    // 商家已发布，价格、库存、限购、开售时间等核心规则锁定
    PUBLISHED,

    // 活动结束，后续定时任务会使用
    FINISHED,

    // 活动取消，后续管理功能会使用
    CANCELLED
}