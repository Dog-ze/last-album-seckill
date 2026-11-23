package com.album.last.support.service;

import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.notification.realtime.NotificationCreated;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.support.SupportMessage;
import com.album.last.support.SupportMessageRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupportServiceTest {
    @Mock OrderRepository orders;
    @Mock MerchantRepository merchants;
    @Mock SupportConversationRepository conversations;
    @Mock SupportMessageRepository messages;
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks SupportService service;

    private final LoginUser fan = new LoginUser(1L, "fan", UserRole.FAN);
    private final LoginUser otherFan = new LoginUser(2L, "other", UserRole.FAN);
    private final LoginUser admin = new LoginUser(3L, "admin", UserRole.ADMIN);
    private final LoginUser merchant = new LoginUser(4L, "merchant", UserRole.MERCHANT);

    @Test
    void fanMerchantMessagesIncludeOrderAndUnreadStatus() {
        SupportMessage message = new SupportMessage();
        message.setId(8L);
        message.setConversationId(5L);
        message.setContent("已发货");
        message.setRead(false);
        when(messages.findMerchantMessagesForFan(1L, true, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(java.util.Collections.singletonList(new Object[]{message, 10L}), PageRequest.of(0, 20), 1));
        var result = service.getMerchantMessages(fan, true, 0, 20);
        assertEquals(10L, result.items().get(0).orderId());
        assertEquals("已发货", result.items().get(0).content());
        assertFalse(result.items().get(0).read());
        assertEquals(1, result.totalElements());
    }

    @Test
    void merchantMessageListRejectsNonFans() {
        assertStatus(HttpStatus.UNAUTHORIZED, () -> service.getMerchantMessages(null, false, 0, 20));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMerchantMessages(merchant, false, 0, 20));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMerchantMessages(admin, false, 0, 20));
        verifyNoInteractions(messages);
    }

    @Test
    void ownerCreatesConversationForOrder() {
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order(1L)));
        when(conversations.findByOrderId(10L)).thenReturn(Optional.empty());
        when(conversations.save(any())).thenAnswer(inv -> {
            SupportConversation item = inv.getArgument(0);
            item.setId(5L);
            return item;
        });

        var result = service.createConversation(fan, 10L);
        assertEquals(5L, result.id());
        assertEquals(10L, result.orderId());
        assertEquals(1L, result.fanId());
    }

    @Test
    void existingConversationIsReused() {
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order(1L)));
        when(conversations.findByOrderId(10L)).thenReturn(Optional.of(conversation()));
        assertEquals(5L, service.createConversation(fan, 10L).id());
        verify(conversations, never()).save(any());
    }

    @Test
    void cannotCreateConversationForAnotherUsersOrder() {
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order(1L)));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.createConversation(otherFan, 10L));
        verify(conversations, never()).save(any());
    }

    @Test
    void missingOrderReturnsNotFound() {
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.createConversation(fan, 10L));
    }

    @Test
    void onlyFansMayCreateConversationsAndListTheirOwn() {
        assertStatus(HttpStatus.UNAUTHORIZED, () -> service.createConversation(null, 10L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.createConversation(admin, 10L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMyConversations(merchant, 0, 20));
    }

    @Test
    void fanAndOrderMerchantCanSendMessages() {
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation()));
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(merchant(30L)));
        when(orders.findById(10L)).thenReturn(Optional.of(order(1L)));
        when(messages.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var fanMessage = service.sendMessage(fan, 5L, "  请问订单情况  ");
        var merchantMessage = service.sendMessage(merchant, 5L, "正在处理");
        assertEquals("请问订单情况", fanMessage.content());
        assertEquals("FAN", fanMessage.senderRole());
        assertEquals(1L, fanMessage.senderId());
        assertEquals("MERCHANT", merchantMessage.senderRole());
        assertEquals(4L, merchantMessage.senderId());
        verify(eventPublisher, times(1)).publishEvent(new NotificationCreated(1L));
    }

    @Test
    void strangersAndOtherMerchantsCannotReadOrWriteConversation() {
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation()));
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(merchant(40L)));
        when(orders.findById(10L)).thenReturn(Optional.of(order(1L)));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMessages(otherFan, 5L, 0, 20));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.sendMessage(otherFan, 5L, "hello"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.sendMessage(merchant, 5L, "hello"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMessages(merchant, 5L, 0, 20));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMessages(admin, 5L, 0, 20));
        verify(messages, never()).save(any());
    }

    @Test
    void missingConversationAndMissingLoginAreRejected() {
        assertStatus(HttpStatus.UNAUTHORIZED, () -> service.getMessages(null, 5L, 0, 20));
        when(conversations.findById(5L)).thenReturn(Optional.empty());
        assertStatus(HttpStatus.NOT_FOUND, () -> service.getMessages(fan, 5L, 0, 20));
    }

    @Test
    void messageMustHaveContentWithinLengthLimit() {
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation()));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.sendMessage(fan, 5L, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.sendMessage(fan, 5L, "  "));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.sendMessage(fan, 5L, "a".repeat(1001)));
        when(messages.save(any())).thenAnswer(inv -> inv.getArgument(0));
        assertEquals(1000, service.sendMessage(fan, 5L, "a".repeat(1000)).content().length());
    }

    @Test
    void conversationListsAreScopedAndPaginated() {
        var page = new PageImpl<>(List.of(conversation()), PageRequest.of(0, 1), 3);
        when(conversations.findByFanIdOrderByIdDesc(1L, PageRequest.of(0, 1))).thenReturn(page);
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(merchant(30L)));
        when(conversations.findMerchantConversations(30L, PageRequest.of(0, 1))).thenReturn(page);
        var mine = service.getMyConversations(fan, 0, 1);
        var all = service.getMerchantConversations(merchant, 0, 1);
        assertEquals(3, mine.totalElements());
        assertEquals(3, mine.totalPages());
        assertEquals(5L, all.items().get(0).id());
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMerchantConversations(fan, 0, 1));
    }

    @Test
    void messagesReturnPageContentsForOwnerAndMerchant() {
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation()));
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(merchant(30L)));
        when(orders.findById(10L)).thenReturn(Optional.of(order(1L)));
        SupportMessage message = new SupportMessage();
        message.setId(8L);
        message.setContent("你好");
        when(messages.findByConversationIdOrderByIdAsc(5L, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(message), PageRequest.of(0, 20), 1));
        assertEquals("你好", service.getMessages(fan, 5L, 0, 20).items().get(0).content());
        assertEquals(1, service.getMessages(merchant, 5L, 0, 20).totalElements());
    }

    @Test
    void invalidPaginationIsRejected() {
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.getMyConversations(fan, -1, 20));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.getMyConversations(fan, 0, 0));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.getMyConversations(fan, 0, 101));
    }

    @Test
    void merchantWithoutProfileCannotListOrRead() {
        when(merchants.findByUserId(4L)).thenReturn(Optional.empty());
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation()));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMerchantConversations(merchant, 0, 20));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getMessages(merchant, 5L, 0, 20));
    }

    private static OrderEntity order(long userId) {
        OrderEntity order = new OrderEntity();
        order.setId(10L);
        order.setUserId(userId);
        order.setMerchantId(30L);
        return order;
    }

    private static MerchantEntity merchant(Long id) {
        MerchantEntity merchant = new MerchantEntity();
        merchant.setId(id);
        merchant.setUserId(4L);
        return merchant;
    }

    private static SupportConversation conversation() {
        SupportConversation conversation = new SupportConversation();
        conversation.setId(5L);
        conversation.setOrderId(10L);
        conversation.setFanId(1L);
        return conversation;
    }

    private static void assertStatus(HttpStatus status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }
}
