package com.album.last.support.platform;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class FanPlatformHandoffMessages {

    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(long conversationId, String body) {
        String messageKey = UUID.randomUUID().toString().replace("-", "");
        jdbc.update("""
                INSERT INTO fan_platform_message
                    (conversation_id, sender_type, sender_id, client_message_id, body)
                VALUES (?, 'HANDOFF', 0, ?, ?)
                """, conversationId, messageKey, body);
    }
}
