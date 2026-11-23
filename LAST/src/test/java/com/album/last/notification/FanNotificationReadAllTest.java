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

class FanNotificationReadAllTest {
    private final EntityManager entityManager = mock(EntityManager.class);
    private final FanNotificationService service = new FanNotificationService(entityManager);

    @Test
    void updatesOnlyCurrentFansUnreadNotificationsAndAllowsEmptyResult() {
        Query query = mock(Query.class, RETURNS_SELF);
        when(entityManager.createQuery(anyString())).thenReturn(query);
        when(query.executeUpdate()).thenReturn(3, 0);
        LoginUser fan = new LoginUser(42L, "fan", UserRole.FAN);

        assertEquals(3, service.markAllMyNotificationsRead(fan));
        assertEquals(0, service.markAllMyNotificationsRead(fan));
        verify(query, times(2)).setParameter("userId", 42L);
        verify(entityManager, times(2)).createQuery(org.mockito.ArgumentMatchers.<String>argThat(sql ->
                sql.contains("n.userId = :userId") && sql.contains("n.readAt is null")));
    }

    @Test
    void rejectsOtherRolesBeforeUpdating() {
        var error = assertThrows(ResponseStatusException.class,
                () -> service.markAllMyNotificationsRead(new LoginUser(1L, "admin", UserRole.ADMIN)));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatusCode());
        verifyNoInteractions(entityManager);
    }
}
