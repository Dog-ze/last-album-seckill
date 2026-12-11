package com.album.last.notification.realtime;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import java.util.Optional;
import static org.mockito.Mockito.*;

class NotificationSocketTest {
    @Test
    void applicantCanReceiveApprovalButOtherRecipientsCannot() throws Exception {
        TokenService tokens = mock(TokenService.class);
        when(tokens.findLoginUser("applicant")).thenReturn(
                Optional.of(new LoginUser(7L, "applicant", UserRole.MERCHANT_APPLICANT)));
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("applicant-session");
        when(session.isOpen()).thenReturn(true);
        NotificationSocket socket = new NotificationSocket(tokens);
        socket.handleMessage(session, new TextMessage("applicant"));
        verify(session).sendMessage(argThat(m -> "READY".equals(m.getPayload())));
        clearInvocations(session);
        socket.onNotification(new NotificationCreated(8L));
        verify(session, never()).sendMessage(any());
        socket.onNotification(new NotificationCreated(7L));
        verify(session).sendMessage(argThat(m -> "NOTIFICATION".equals(m.getPayload())));
        when(tokens.findLoginUser("applicant")).thenReturn(Optional.empty());
        clearInvocations(session);
        socket.onNotification(new NotificationCreated(7L));
        verify(session, never()).sendMessage(any());
        verify(session).close(any());
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"FAN", "MERCHANT"})
    void sendsOnlyToAuthenticatedRecipient(UserRole role) throws Exception {
        TokenService tokens = mock(TokenService.class);
        when(tokens.findLoginUser("a")).thenReturn(Optional.of(new LoginUser(1L, "a", role)));
        when(tokens.findLoginUser("b")).thenReturn(Optional.of(new LoginUser(2L, "b", role)));
        WebSocketSession a = mock(WebSocketSession.class);
        WebSocketSession b = mock(WebSocketSession.class);
        when(a.getId()).thenReturn("a");
        when(b.getId()).thenReturn("b");
        when(a.isOpen()).thenReturn(true);
        when(b.isOpen()).thenReturn(true);
        NotificationSocket socket = new NotificationSocket(tokens);
        socket.handleMessage(a, new TextMessage("a"));
        socket.handleMessage(b, new TextMessage("b"));
        clearInvocations(a, b);
        socket.onNotification(new NotificationCreated(1L));
        verify(a).sendMessage(argThat(message -> "NOTIFICATION".equals(message.getPayload())));
        verify(b, never()).sendMessage(any());

        clearInvocations(a, b);
        socket.onNotification(new NotificationCreated(1L, 38L));
        if (role == UserRole.FAN) {
            verify(a).sendMessage(argThat(message -> "PLATFORM_REPLY:38".equals(message.getPayload())));
        } else {
            verify(a, never()).sendMessage(any());
        }
        verify(b, never()).sendMessage(any());
    }
}
