package com.album.last.notification;

import com.album.last.auth.LoginUser;
import com.album.last.notification.service.FanNotificationService;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FanMessageReadServiceTest {
    private final EntityManager entityManager = mock(EntityManager.class);
    private final FanNotificationService service = new FanNotificationService(entityManager);
    private final LoginUser fan = new LoginUser(42L, "fan", UserRole.FAN);

    @Test
    void marksBothTypesAndScopesSupportMessagesToCurrentFan() {
        Query query = mock(Query.class, RETURNS_SELF);
        when(entityManager.createQuery(anyString())).thenReturn(query);
        when(query.executeUpdate()).thenReturn(2, 3, 0, 0);
        var first = service.markAllMessagesRead(fan);
        var repeated = service.markAllMessagesRead(fan);
        assertEquals(2, first.notificationCount());
        assertEquals(3, first.supportMessageCount());
        assertEquals(0, repeated.notificationCount());
        assertEquals(0, repeated.supportMessageCount());
        verify(query, times(4)).setParameter("userId", 42L);
        verify(entityManager, times(2)).createQuery(org.mockito.ArgumentMatchers.<String>argThat(sql -> sql.contains("c.fanId = :userId")
                && sql.contains("m.senderRole = 'MERCHANT'") && sql.contains("m.read = false")));
    }

    @Test
    void rejectsAnonymousAndNonFanWithoutUpdating() {
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> service.markAllMessagesRead(null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.markAllMessagesRead(new LoginUser(5L, "merchant", UserRole.MERCHANT))).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.markAllMessagesRead(new LoginUser(6L, "admin", UserRole.ADMIN))).getStatusCode());
        verifyNoInteractions(entityManager);
    }

    @Test
    void propagatesDatabaseFailureInsteadOfReportingSuccess() {
        Query query = mock(Query.class, RETURNS_SELF);
        when(query.executeUpdate()).thenReturn(1);
        when(entityManager.createQuery(anyString())).thenReturn(query).thenThrow(new IllegalStateException("database unavailable"));
        assertThrows(IllegalStateException.class, () -> service.markAllMessagesRead(fan));
    }
}
