package com.album.last.album.platformsupport;

import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.user.UserRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformSupportControllerTest {
    private final EntityManager em = mock(EntityManager.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final PlatformSupportController controller = new PlatformSupportController(em, merchants, mock(JdbcTemplate.class));
    private final LoginUser merchant = new LoginUser(1L, "merchant", UserRole.MERCHANT);
    private final LoginUser admin = new LoginUser(2L, "admin", UserRole.ADMIN);
    private final LoginUser fan = new LoginUser(3L, "fan", UserRole.FAN);

    private PlatformConversation conversation(long merchantId) {
        PlatformConversation c = new PlatformConversation(); c.setId(9L); c.setMerchantId(merchantId);
        when(em.find(PlatformConversation.class, 9L)).thenReturn(c);
        return c;
    }

    private void merchantBelongsTo(long merchantId) {
        MerchantEntity m = new MerchantEntity(); m.setId(merchantId); m.setUserId(1L);
        when(merchants.findByUserId(1L)).thenReturn(Optional.of(m));
    }

    @Test
    void merchantAndAdminCanSendMessages() {
        conversation(10L); merchantBelongsTo(10L);
        var merchantMessage = controller.sendMessage(merchant, 9L, new PlatformSupportController.SendMessageRequest("  你好  ", null)).getData();
        var adminMessage = controller.sendMessage(admin, 9L, new PlatformSupportController.SendMessageRequest("收到", null)).getData();
        assertEquals("你好", merchantMessage.content());
        assertEquals("MERCHANT", merchantMessage.senderRole());
        assertEquals("ADMIN", adminMessage.senderRole());
        ArgumentCaptor<PlatformMessage> captor = ArgumentCaptor.forClass(PlatformMessage.class);
        verify(em, times(2)).persist(captor.capture());
        assertTrue(captor.getAllValues().stream().noneMatch(PlatformMessage::isRead));
    }

    @Test
    void rejectsOtherMerchantFanAndInvalidMessages() {
        conversation(11L); merchantBelongsTo(10L);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> controller.listMessages(merchant, 9L, 0, 20)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> controller.sendMessage(fan, 9L, new PlatformSupportController.SendMessageRequest("hi", null))).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class, () -> controller.unreadCount(null)).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> controller.sendMessage(admin, 9L, new PlatformSupportController.SendMessageRequest(" ", null))).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> controller.sendMessage(admin, 9L, new PlatformSupportController.SendMessageRequest("x".repeat(1001), null))).getStatusCode());
        verify(em, never()).persist(any());
    }

    @Test
    void markingReadChecksConversationAndOnlyMarksOppositeSide() {
        conversation(10L); merchantBelongsTo(10L);
        PlatformMessage message = new PlatformMessage(); message.setId(12L); message.setConversationId(9L);
        when(em.find(PlatformMessage.class, 12L)).thenReturn(message);
        Query update = mock(Query.class, RETURNS_SELF);
        when(em.createQuery(startsWith("update PlatformMessage"))).thenReturn(update);
        when(update.executeUpdate()).thenReturn(2);
        assertEquals(2, controller.markRead(merchant, 9L, new PlatformSupportController.MarkReadRequest(12L)).getData().updatedCount());
        verify(update).setParameter("senderRole", "ADMIN");
        verify(update).setParameter("conversationId", 9L);
        verify(update).setParameter("lastMessageId", 12L);
        message.setConversationId(99L);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> controller.markRead(merchant, 9L, new PlatformSupportController.MarkReadRequest(12L))).getStatusCode());
        verify(update, times(1)).executeUpdate();
    }

    @Test
    @SuppressWarnings("unchecked")
    void messageHistoryUsesNewestFirstAndPagination() {
        conversation(10L);
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        TypedQuery<PlatformMessage> messages = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains("select count(m)"), eq(Long.class))).thenReturn(count);
        when(em.createQuery(contains("order by m.id desc"), eq(PlatformMessage.class))).thenReturn(messages);
        PlatformMessage first = new PlatformMessage(); first.setId(8L); first.setContent("new");
        PlatformMessage second = new PlatformMessage(); second.setId(7L); second.setContent("old");
        when(count.getSingleResult()).thenReturn(22L);
        when(messages.getResultList()).thenReturn(List.of(first, second));
        var result = controller.listMessages(admin, 9L, 1, 20).getData();
        assertEquals(22, result.total()); assertEquals(List.of(8L, 7L), result.items().stream().map(PlatformSupportController.MessageResponse::id).toList());
        verify(messages).setFirstResult(20); verify(messages).setMaxResults(20);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () -> controller.listMessages(admin, 9L, -1, 20)).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void unreadCountsUseTheCorrectSenderAndMerchant() {
        merchantBelongsTo(10L);
        TypedQuery<Long> count = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(contains("select count(m)"), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(3L, 2L);
        assertEquals(3, controller.unreadCount(admin).getData().unreadCount());
        assertEquals(2, controller.unreadCount(merchant).getData().unreadCount());
        verify(count).setParameter("senderRole", "MERCHANT");
        verify(count).setParameter("senderRole", "ADMIN");
        verify(count).setParameter("merchantId", 10L);
    }
}
