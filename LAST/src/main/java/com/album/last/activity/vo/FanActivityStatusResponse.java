package com.album.last.activity.vo;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class FanActivityStatusResponse {

    private Long activityId;

    /**
     * NOT_STARTED：未开始
     * ON_SALE：抢购进行中
     * SOLD_OUT：已售罄
     * STOCK_UNAVAILABLE：库存暂不可用
     * ENDED：已结束
     */
    private String saleStatus;

    private Integer remainingStock;

    private LocalDateTime saleStartTime;

    private LocalDateTime saleEndTime;

    /**
     * 后端当前时间，前端可用于校准倒计时。
     */
    private LocalDateTime serverTime;
}
