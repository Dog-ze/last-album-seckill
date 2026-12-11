package com.album.last.notification.realtime;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

class NotificationTransactionTest {
    @Configuration @EnableTransactionManagement
    static class Config {
        @Bean NotificationDelivery delivery(NotificationSocket socket) { return new NotificationDelivery(socket, Optional.empty()); }
        @Bean TokenService tokens() { return mock(TokenService.class); }
        @Bean NotificationSocket socket(TokenService tokens) { return new NotificationSocket(tokens); }
    }
    static class FakeTransactionManager extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object tx, TransactionDefinition definition) {}
        @Override protected void doCommit(DefaultTransactionStatus status) {}
        @Override protected void doRollback(DefaultTransactionStatus status) {}
    }
    @Test
    void sendsAfterCommitButNotAfterRollback() throws Exception {
        try (var context = new AnnotationConfigApplicationContext(Config.class)) {
            TokenService tokens = context.getBean(TokenService.class);
            when(tokens.findLoginUser("token")).thenReturn(Optional.of(new LoginUser(1L, "fan", UserRole.FAN)));
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.getId()).thenReturn("session");
            when(session.isOpen()).thenReturn(true);
            context.getBean(NotificationSocket.class).handleMessage(session, new TextMessage("token"));
            clearInvocations(session);
            TransactionTemplate transaction = new TransactionTemplate(new FakeTransactionManager());
            transaction.executeWithoutResult(status -> {
                context.publishEvent(new NotificationCreated(1L, 38L));
                assertDoesNotThrow(() -> verify(session, never()).sendMessage(any()));
                status.setRollbackOnly();
            });
            verify(session, never()).sendMessage(any());
            transaction.executeWithoutResult(status -> {
                context.publishEvent(new NotificationCreated(1L));
                assertDoesNotThrow(() -> verify(session, never()).sendMessage(any()));
            });
            verify(session).sendMessage(argThat(message -> "NOTIFICATION".equals(message.getPayload())));
            clearInvocations(session);
            transaction.executeWithoutResult(status -> {
                context.publishEvent(new NotificationCreated(1L, 38L));
                assertDoesNotThrow(() -> verify(session, never()).sendMessage(any()));
            });
            verify(session).sendMessage(argThat(message -> "PLATFORM_REPLY:38".equals(message.getPayload())));
        }
    }
}
