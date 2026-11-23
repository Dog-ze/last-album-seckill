package com.album.last.order.seckill;

/**
 * Redis Lua 脚本执行后的抢购结果。
 */
public enum SeckillRedisResult {

    // 成功占用一个库存名额
    SUCCESS,

    // Redis 库存已经为 0
    SOLD_OUT,

    // 同一用户已抢过本场活动
    DUPLICATE,

    // Redis 中没有该活动库存
    STOCK_NOT_INITIALIZED
}