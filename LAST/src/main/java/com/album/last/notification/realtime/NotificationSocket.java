package com.album.last.notification.realtime;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.user.UserRole;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@lombok.extern.slf4j.Slf4j
@Component
public class NotificationSocket extends TextWebSocketHandler {

    /**
     * 保存一个已认证的连接。
     */
    private record Connected(
            WebSocketSession session,
            String token,
            Long userId
    ) {
    }

    /**
     * 当前进程中已认证的 WebSocket 连接。
     *
     * key：WebSocket 连接 ID
     * value：连接、登录 Token 和用户 ID
     */
    private final ConcurrentHashMap<String, Connected> clients =
            new ConcurrentHashMap<>();

    private final TokenService tokens;

    public NotificationSocket(TokenService tokens) {
        this.tokens = tokens;
    }

    /**
     * 连接建立后，等待客户端发送 Token。
     *
     * 客户端需要在 10 秒内发送第一条认证消息。
     */
    @Override
    public void afterConnectionEstablished(
            WebSocketSession session
    ) {
        session.setTextMessageSizeLimit(256);

        CompletableFuture
                .delayedExecutor(10, TimeUnit.SECONDS)
                .execute(() -> {
                    if (!clients.containsKey(session.getId())) {
                        close(
                                session,
                                CloseStatus.POLICY_VIOLATION
                        );
                    }
                });
    }

    /**
     * 第一条消息必须是粉丝、商家或商家申请人的登录 Token。
     *
     * 认证成功后，返回 READY。
     */
    @Override
    protected void handleTextMessage(
            WebSocketSession session,
            TextMessage message
    ) throws Exception {
        if (clients.containsKey(session.getId())) {
            if ("ping".equalsIgnoreCase(message.getPayload())) {
                synchronized (session) {
                    if (session.isOpen()) session.sendMessage(new TextMessage("pong"));
                }
                return;
            }
            close(
                    session,
                    CloseStatus.POLICY_VIOLATION
            );
            return;
        }

        String token = message.getPayload();

        LoginUser user = tokens.findLoginUser(token)
                .orElse(null);

        if (
                !canReceiveNotification(user)
        ) {
            close(
                    session,
                    CloseStatus.POLICY_VIOLATION
            );
            return;
        }

        clients.put(
                session.getId(),
                new Connected(
                        session,
                        token,
                        user.getId()
                )
        );

        synchronized (session) {
            if (session.isOpen()) {
                session.sendMessage(
                        new TextMessage("READY")
                );
            }
        }
    }

    private boolean canReceiveNotification(LoginUser user) {
        return user != null && (user.getRole() == UserRole.FAN
                || user.getRole() == UserRole.MERCHANT
                || user.getRole() == UserRole.MERCHANT_APPLICANT);
    }

    /**
     * 数据库事务提交成功后执行。
     *
     * 只向当前进程中属于目标用户的连接发送提示。
     * 如果 Token 已失效，不再发送。
     */
    public void onNotification(NotificationCreated event) {
        for (Connected client : clients.values()) {
            if (!client.userId().equals(event.userId())) {
                continue;
            }

            try {
                LoginUser user = tokens
                        .findLoginUser(client.token())
                        .orElse(null);

                if (
                        !canReceiveNotification(user)
                                || !user.getId().equals(client.userId())
                ) {
                    clients.remove(client.session().getId());

                    close(
                            client.session(),
                            CloseStatus.POLICY_VIOLATION
                    );

                    continue;
                }

                if (event.platformConversationId() != null && user.getRole() != UserRole.FAN) {
                    continue;
                }
                String payload = event.platformConversationId() == null
                        ? "NOTIFICATION"
                        : "PLATFORM_REPLY:" + event.platformConversationId();
                synchronized (client.session()) {
                    if (client.session().isOpen()) {
                        client.session().sendMessage(
                                new TextMessage(payload)
                        );
                    }
                }
            } catch (Exception exception) {
                log.warn("Notification delivery failed: sessionId={}", client.session().getId(), exception);
                clients.remove(client.session().getId());

                close(
                        client.session(),
                        CloseStatus.SERVER_ERROR
                );
            }
        }
    }

    /**
     * 连接关闭时移除记录。
     */
    @Override
    public void afterConnectionClosed(
            WebSocketSession session,
            CloseStatus status
    ) {
        clients.remove(session.getId());
    }

    /**
     * 连接发生异常时清理记录。
     */
    @Override
    public void handleTransportError(
            WebSocketSession session,
            Throwable exception
    ) {
        clients.remove(session.getId());

        close(
                session,
                CloseStatus.SERVER_ERROR
        );
    }

    /**
     * 关闭连接，忽略异常。
     */
    private static void close(
            WebSocketSession session,
            CloseStatus status
    ) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            log.debug("Socket close failed: sessionId={}", session.getId(), ignored);
        }
    }
}
