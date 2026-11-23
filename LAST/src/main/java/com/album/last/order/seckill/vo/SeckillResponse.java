package com.album.last.order.seckill.vo;

import com.album.last.order.seckill.SeckillRedisResult;
import lombok.AllArgsConstructor;
import lombok.Getter;
// 秒杀请求响应对象
@Getter
@AllArgsConstructor
public class SeckillResponse {

    private Long activityId;

    private SeckillRedisResult result;

    /**
     * 只有 Redis 抢购成功时才有值。
     * 前端使用它查询异步建单结果。
     */
    private String requestId;

    private String message;
}