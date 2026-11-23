package com.album.last.waitlist.controller;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import com.album.last.waitlist.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import java.util.List;

class AdminWaitlistControllerTest {
    private final EntityManager entityManager = mock(EntityManager.class);
    private final AdminWaitlistController controller = new AdminWaitlistController(entityManager);

    @Test
    void invalidFiltersAndPaginationAreRejectedBeforeQuerying() {
        var invalidId = assertThrows(ResponseStatusException.class,
                () -> controller.listEntries(0L, null, null, 0, 20));
        var invalidPage = assertThrows(ResponseStatusException.class,
                () -> controller.listRecords(null, null, null, 0, 101));
        assertEquals(HttpStatus.BAD_REQUEST, invalidId.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, invalidPage.getStatusCode());
        verifyNoInteractions(entityManager);
    }

    @Test
    @SuppressWarnings("unchecked")
    void queueFiltersAndPageAreAppliedToCountAndDataQueries() {
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        TypedQuery<Object[]> data = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManager.createQuery(startsWith("select count(w)"), eq(Long.class))).thenReturn(count);
        when(entityManager.createQuery(startsWith("select w, a.name"), eq(Object[].class))).thenReturn(data);
        when(count.getSingleResult()).thenReturn(45L);
        when(data.getResultList()).thenReturn(List.of());

        var result = controller.listEntries(2L, 3L, WaitlistStatus.WAITING, 1, 20).getData();

        assertEquals(45L, result.total());
        assertEquals(1, result.page());
        verify(count).setParameter("merchantId", 2L);
        verify(count).setParameter("activityId", 3L);
        verify(count).setParameter("status", WaitlistStatus.WAITING);
        verify(data).setParameter("merchantId", 2L);
        verify(data).setParameter("activityId", 3L);
        verify(data).setParameter("status", WaitlistStatus.WAITING);
        verify(data).setFirstResult(20);
        verify(data).setMaxResults(20);
    }
}
