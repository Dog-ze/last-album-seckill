package com.album.last.notification.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.notifications.broadcast", havingValue = "true")
public class NotificationBroadcast {
    private static final Logger log = LoggerFactory.getLogger(NotificationBroadcast.class);
    private final StringRedisTemplate redis;
    private final ChannelTopic topic;

    public NotificationBroadcast(StringRedisTemplate redis,
            @Value("${app.notifications.channel:last:notifications}") String channel) {
        this.redis = redis;
        this.topic = new ChannelTopic(channel);
    }

    public void publish(NotificationCreated event) {
        String payload = event.userId().toString();
        if (event.platformConversationId() != null) {
            payload += ":" + event.platformConversationId();
        }
        redis.convertAndSend(topic.getTopic(), payload);
    }

    @Bean
    RedisMessageListenerContainer notificationListener(RedisConnectionFactory factory,
                                                       NotificationSocket socket) {
        var listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(factory);
        listener.addMessageListener((message, pattern) -> {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            String[] parts = payload.split(":", 2);
            NotificationCreated event;
            try {
                Long conversation = parts.length == 2 ? Long.valueOf(parts[1]) : null;
                event = new NotificationCreated(Long.valueOf(parts[0]), conversation);
            } catch (NumberFormatException invalid) {
                log.warn("Ignoring invalid notification on {}", topic.getTopic());
                return;
            }
            socket.onNotification(event);
        }, topic);
        return listener;
    }
}
