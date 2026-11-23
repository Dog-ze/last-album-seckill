package com.album.last.order.seckill.vo;

import com.album.last.order.seckill.SeckillRequestStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

// 秒杀请求结果响应对象
@Getter
@AllArgsConstructor
public class SeckillResultResponse {

    private String requestId;

    private Long activityId;

    private SeckillRequestStatus status;

    private Long orderId;

    private String message;
}