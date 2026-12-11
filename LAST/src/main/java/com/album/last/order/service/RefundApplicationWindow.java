package com.album.last.order.service;

import com.album.last.activity.ActivityEntity;
import com.album.last.activity.ActivityStatus;

import java.time.LocalDateTime;

final class RefundApplicationWindow {

    private RefundApplicationWindow() {
    }

    static LocalDateTime deadline(ActivityEntity activity) {
        return activity == null || activity.getSaleEndTime() == null
                ? null
                : activity.getSaleEndTime().minusMinutes(5);
    }

    static String rejectionReason(ActivityEntity activity, LocalDateTime now) {
        LocalDateTime deadline = deadline(activity);
        if (deadline == null || activity.getStatus() != ActivityStatus.PUBLISHED
                || activity.getSaleStartTime() == null) {
            return "活动当前不允许退款";
        }
        if (now.isBefore(activity.getSaleStartTime())) {
            return "活动尚未开始，暂不能退款";
        }
        if (!now.isBefore(deadline)) {
            return "活动结束前 5 分钟内不能退款";
        }
        return null;
    }
}
