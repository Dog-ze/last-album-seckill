package com.album.last.waitlist.vo;

import com.album.last.waitlist.WaitlistEntryEntity;
import com.album.last.waitlist.WaitlistStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 粉丝端候补状态响应。
 *
 * 不返回候补排名，符合“不显示候补顺序”的业务规则。
 */
@Getter
@AllArgsConstructor
public class WaitlistResponse {

    private Long id;

    private Long activityId;

    private WaitlistStatus status;

    private Long orderId;

    private LocalDateTime joinedAt;

    private LocalDateTime offeredAt;

    public static WaitlistResponse from(WaitlistEntryEntity entry) {
        return new WaitlistResponse(
                entry.getId(),
                entry.getActivityId(),
                entry.getStatus(),
                entry.getOrderId(),
                entry.getJoinedAt(),
                entry.getOfferedAt()
        );
    }
}