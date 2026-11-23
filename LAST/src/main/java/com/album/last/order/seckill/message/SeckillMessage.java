package com.album.last.order.seckill.message;

public record SeckillMessage(
        String requestId,
        Long activityId,
        Long userId
) {
    public void validate() {
        if (requestId == null || requestId.isBlank() || requestId.length() > 40
                || activityId == null || activityId <= 0 || userId == null || userId <= 0)
            throw new IllegalArgumentException("Invalid seckill message");
    }
}