package com.album.last.support.platform;

import com.album.last.notification.realtime.NotificationCreated;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class FanPlatformReplyNotifier {
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public void publish(long conversationId) {
        Long fanId = jdbc.queryForObject("""
                SELECT fan_id FROM fan_platform_conversation WHERE id = ?
                """, Long.class, conversationId);
        events.publishEvent(new NotificationCreated(fanId, conversationId));
    }
}
