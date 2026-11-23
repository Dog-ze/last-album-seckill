package com.album.last.notification.realtime;

/**
 * 通知创建事件。
 *
 * 只保存接收用户 ID。
 * 通知详情仍由前端通过原有通知接口查询。
 */
public record NotificationCreated(Long userId) {
}