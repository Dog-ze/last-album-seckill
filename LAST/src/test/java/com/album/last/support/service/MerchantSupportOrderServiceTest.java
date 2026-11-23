package com.album.last.support.service;

import com.album.last.album.AlbumEntity;
import com.album.last.album.AlbumRepository;
import com.album.last.auth.LoginUser;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.order.OrderStatus;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MerchantSupportOrderServiceTest {
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final SupportConversationRepository conversations = mock(SupportConversationRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final AlbumRepository albums = mock(AlbumRepository.class);
    private final MerchantSupportOrderService service = new MerchantSupportOrderService(merchants, conversations, orders, albums);
    private final LoginUser merchant = new LoginUser(4L, "merchant", UserRole.MERCHANT);

    private void setupOrder(long owner) {
        MerchantEntity profile = new MerchantEntity(); profile.setId(30L);
        SupportConversation conversation = new SupportConversation(); conversation.setOrderId(10L);
        OrderEntity order = new OrderEntity(); order.setId(10L); order.setOrderNo("ALB10"); order.setMerchantId(owner); order.setAlbumId(8L); order.setStatus(OrderStatus.PAID); order.setQuantity(1); order.setTotalAmount(new BigDecimal("138.00"));
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(profile));
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation));
        when(orders.findById(10L)).thenReturn(Optional.of(order));
    }

    @Test void ownerGetsOrderAndAlbum() {
        setupOrder(30L);
        AlbumEntity album = new AlbumEntity(); album.setName("专辑"); album.setArtistName("歌手");
        when(albums.findById(8L)).thenReturn(Optional.of(album));
        var result = service.getConversationOrder(merchant, 5L);
        assertEquals("ALB10", result.orderNo()); assertEquals("专辑", result.albumName());
        assertEquals(OrderStatus.PAID, result.status()); assertEquals(new BigDecimal("138.00"), result.totalAmount());
    }

    @Test void otherMerchantCannotViewOrderOrAlbum() {
        setupOrder(99L);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> service.getConversationOrder(merchant, 5L)).getStatusCode());
        verifyNoInteractions(albums);
    }

    @Test void rejectsAnonymousAndOtherRoles() {
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class, () -> service.getConversationOrder(null, 5L)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () -> service.getConversationOrder(new LoginUser(1L, "fan", UserRole.FAN), 5L)).getStatusCode());
        verifyNoInteractions(merchants, conversations, orders, albums);
    }

    @Test void missingAlbumUsesFallback() {
        setupOrder(30L);
        when(albums.findById(8L)).thenReturn(Optional.empty());
        assertEquals("专辑信息不存在", service.getConversationOrder(merchant, 5L).albumName());
    }

    @Test void missingConversationReturnsNotFound() {
        MerchantEntity profile = new MerchantEntity(); profile.setId(30L);
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(profile));
        when(conversations.findById(5L)).thenReturn(Optional.empty());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class, () -> service.getConversationOrder(merchant, 5L)).getStatusCode());
    }
}
