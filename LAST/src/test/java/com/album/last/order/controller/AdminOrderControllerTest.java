package com.album.last.order.controller;

import com.album.last.order.OrderEntity;
import com.album.last.order.OrderStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminOrderControllerTest {
    private final EntityManager entityManager = mock(EntityManager.class);
    private final AdminOrderController controller = new AdminOrderController(entityManager);

    @Test
    void rejectsInvalidPaginationWithoutQuerying() {
        for (int[] args : new int[][]{{-1, 20}, {0, 0}, {0, 101}, {Integer.MAX_VALUE, 2}}) {
            var error = assertThrows(ResponseStatusException.class,
                    () -> controller.listOrders(null, null, null, args[0], args[1]));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verifyNoInteractions(entityManager);
    }

    @Test
    @SuppressWarnings("unchecked")
    void appliesFiltersAndPaginationAndReturnsOrderDetails() {
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        TypedQuery<Object[]> data = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManager.createQuery(startsWith("select count(o)"), eq(Long.class))).thenReturn(count);
        when(entityManager.createQuery(startsWith("select o, u.username"), eq(Object[].class))).thenReturn(data);
        when(count.getSingleResult()).thenReturn(21L);
        OrderEntity order = new OrderEntity();
        order.setId(5L); order.setOrderNo("ALB123"); order.setUserId(2L);
        order.setMerchantId(3L); order.setStatus(OrderStatus.PAID);
        order.setTotalAmount(new BigDecimal("138.00"));
        when(data.getResultList()).thenReturn(Collections.singletonList(new Object[]{order, "fan", "商家"}));

        var result = controller.listOrders(" ALB123 ", " fan ", OrderStatus.PAID, 1, 20).getData();
        assertEquals(21, result.total());
        assertEquals(1, result.page());
        assertEquals("ALB123", result.items().get(0).orderNo());
        assertEquals("fan", result.items().get(0).username());
        assertEquals("商家", result.items().get(0).merchantName());
        assertEquals(new BigDecimal("138.00"), result.items().get(0).totalAmount());
        for (TypedQuery<?> query : new TypedQuery<?>[]{count, data}) {
            verify(query).setParameter("orderNo", "ALB123");
            verify(query).setParameter("username", "fan");
            verify(query).setParameter("status", OrderStatus.PAID);
        }
        verify(data).setFirstResult(20);
        verify(data).setMaxResults(20);
    }

    @Test
    @SuppressWarnings("unchecked")
    void blankFiltersReturnEmptyResultsWithoutApplyingParameters() {
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        TypedQuery<Object[]> data = mock(TypedQuery.class, RETURNS_SELF);
        when(entityManager.createQuery(startsWith("select count(o)"), eq(Long.class))).thenReturn(count);
        when(entityManager.createQuery(startsWith("select o, u.username"), eq(Object[].class))).thenReturn(data);
        when(count.getSingleResult()).thenReturn(0L);
        when(data.getResultList()).thenReturn(Collections.emptyList());
        var result = controller.listOrders(" ", "", null, 0, 20).getData();
        assertEquals(0, result.total());
        assertTrue(result.items().isEmpty());
        verify(count, never()).setParameter(anyString(), any());
        verify(data, never()).setParameter(anyString(), any());
    }

    @Test
    void rejectsInvalidMerchantAndActivityIds() {
        for (Long[] ids : new Long[][]{{0L, null}, {-1L, null}, {null, 0L}, {null, -1L}}) {
            var error = assertThrows(ResponseStatusException.class,
                    () -> controller.searchOrders(null, null, null, ids[0], ids[1], 0, 20));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verifyNoInteractions(entityManager);
    }

    @Test
    @SuppressWarnings("unchecked")
    void filtersByMerchantAndActivityIndividuallyAndTogether() {
        for (Long[] ids : new Long[][]{{3L, null}, {null, 5L}, {3L, 5L}}) {
            reset(entityManager);
            TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
            TypedQuery<Object[]> data = mock(TypedQuery.class, RETURNS_SELF);
            when(entityManager.createQuery(startsWith("select count(o)"), eq(Long.class))).thenReturn(count);
            when(entityManager.createQuery(startsWith("select o, u.username"), eq(Object[].class))).thenReturn(data);
            when(count.getSingleResult()).thenReturn(0L);
            when(data.getResultList()).thenReturn(Collections.emptyList());
            var result = controller.searchOrders(null, null, OrderStatus.PAID, ids[0], ids[1], 1, 20).getData();
            assertEquals(0, result.total());
            for (TypedQuery<?> query : new TypedQuery<?>[]{count, data}) {
                verify(query).setParameter("status", OrderStatus.PAID);
                if (ids[0] != null) verify(query).setParameter("merchantId", ids[0]);
                else verify(query, never()).setParameter(eq("merchantId"), any());
                if (ids[1] != null) verify(query).setParameter("activityId", ids[1]);
                else verify(query, never()).setParameter(eq("activityId"), any());
            }
            verify(data).setFirstResult(20);
        }
    }
}
