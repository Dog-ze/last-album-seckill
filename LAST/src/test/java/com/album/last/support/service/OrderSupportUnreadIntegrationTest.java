package com.album.last.support.service;

import com.album.last.auth.LoginUser;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.support.SupportMessage;
import com.album.last.support.SupportMessageRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Transactional
class OrderSupportUnreadIntegrationTest {
    @Autowired private SupportService service;
    @Autowired private OrderRepository orders;
    @Autowired private SupportConversationRepository conversations;
    @Autowired private SupportMessageRepository messages;

    @Test
    void countsOnlyUnreadMerchantMessagesOnRequestedOwnedOrders() {
        var fan = new LoginUser(59701L, "unread-test", UserRole.FAN);
        var first = createConversation(fan.getId(), fan.getId());
        var second = createConversation(fan.getId(), fan.getId());
        var foreign = createConversation(59702L, 59702L);
        var mismatched = createConversation(59702L, fan.getId());
        addMessage(first, UserRole.MERCHANT, false);
        addMessage(first, UserRole.MERCHANT, true);
        addMessage(first, UserRole.FAN, false);
        var lastUnread = addMessage(first, UserRole.MERCHANT, false);
        addMessage(second, UserRole.MERCHANT, false);
        addMessage(foreign, UserRole.MERCHANT, false);
        addMessage(mismatched, UserRole.MERCHANT, false);

        List<Long> firstPage = List.of(first.getOrderId(), first.getOrderId(),
                foreign.getOrderId(), mismatched.getOrderId());
        assertEquals(Map.of(first.getOrderId(), 2L), service.getUnreadCountsByOrder(fan, firstPage));
        assertEquals(Map.of(second.getOrderId(), 1L),
                service.getUnreadCountsByOrder(fan, List.of(second.getOrderId())));
        assertEquals(2, service.markMessagesAsRead(fan, first.getId(), lastUnread.getId()).updatedCount());
        assertEquals(Map.of(), service.getUnreadCountsByOrder(fan, firstPage));
    }

    private SupportConversation createConversation(Long orderOwner, Long conversationOwner) {
        var order = new OrderEntity();
        order.setOrderNo(UUID.randomUUID().toString());
        order.setActivityId(1L);
        order.setUserId(orderOwner);
        order.setMerchantId(1L);
        order.setAlbumId(1L);
        order.setUnitPrice(BigDecimal.ONE);
        order.setTotalAmount(BigDecimal.ONE);
        order.setStatus(OrderStatus.CLOSED);
        order.setPaymentDeadline(LocalDateTime.now().plusMinutes(10));
        var conversation = new SupportConversation();
        conversation.setOrderId(orders.saveAndFlush(order).getId());
        conversation.setFanId(conversationOwner);
        return conversations.saveAndFlush(conversation);
    }

    private SupportMessage addMessage(SupportConversation conversation, UserRole sender, boolean read) {
        var message = new SupportMessage();
        message.setConversationId(conversation.getId());
        message.setSenderId(sender == UserRole.FAN ? conversation.getFanId() : 1L);
        message.setSenderRole(sender.name());
        message.setContent("test");
        message.setRead(read);
        return messages.saveAndFlush(message);
    }
}
