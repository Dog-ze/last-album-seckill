package com.album.last.notification.realtime;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
@Configuration
@EnableWebSocket
public class NotificationSocketConfig implements WebSocketConfigurer {

    private final NotificationSocket socket;

    public NotificationSocketConfig(NotificationSocket socket) {
        this.socket = socket;
    }

    /**
     * 注册 WebSocket 处理器。
     */
    @Override
    public void registerWebSocketHandlers(
            WebSocketHandlerRegistry registry
    ) {
        registry.addHandler(
                socket,
                "/ws/notifications"
        );
    }
}