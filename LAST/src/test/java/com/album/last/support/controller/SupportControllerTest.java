package com.album.last.support.controller;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.config.SecurityConfig;
import com.album.last.config.TokenAuthenticationFilter;
import com.album.last.merchant.MerchantEntity;
import com.album.last.merchant.MerchantRepository;
import com.album.last.order.OrderEntity;
import com.album.last.order.OrderRepository;
import com.album.last.support.SupportConversation;
import com.album.last.support.SupportConversationRepository;
import com.album.last.support.SupportMessageRepository;
import com.album.last.support.service.SupportService;
import com.album.last.user.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(SupportController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class, SupportService.class})
class SupportControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokens;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean OrderRepository orders;
    @MockitoBean MerchantRepository merchants;
    @MockitoBean SupportConversationRepository conversations;
    @MockitoBean SupportMessageRepository messages;

    @BeforeEach
    void setupTokens() {
        lenient().when(tokens.extractToken(anyString())).thenAnswer(i -> i.<String>getArgument(0).substring(7));
        lenient().when(tokens.findLoginUser("fan")).thenReturn(Optional.of(new LoginUser(1L, "fan", UserRole.FAN)));
        lenient().when(tokens.findLoginUser("other")).thenReturn(Optional.of(new LoginUser(2L, "other", UserRole.FAN)));
        lenient().when(tokens.findLoginUser("admin")).thenReturn(Optional.of(new LoginUser(3L, "admin", UserRole.ADMIN)));
        lenient().when(tokens.findLoginUser("merchant")).thenReturn(Optional.of(new LoginUser(4L, "merchant", UserRole.MERCHANT)));
        lenient().when(tokens.findLoginUser("otherMerchant")).thenReturn(Optional.of(new LoginUser(5L, "otherMerchant", UserRole.MERCHANT)));
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/support/conversations/mine")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/support/orders/10/conversation")).andExpect(status().isUnauthorized());
    }

    @Test
    void batchUnreadCountsValidateInputAndRequireFanIdentity() throws Exception {
        String path = "/api/support/orders/unread-counts";
        String moreThanOnePage = IntStream.rangeClosed(1, 51).mapToObj(Integer::toString)
                .collect(Collectors.joining(",", "[", "]"));

        mvc.perform(post(path).contentType("application/json").content("{\"orderIds\":[10]}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer merchant")
                        .contentType("application/json").content("{\"orderIds\":[10]}"))
                .andExpect(status().isForbidden());
        for (String ids : new String[]{"null", "[0]", "[null]", moreThanOnePage}) {
            mvc.perform(post(path).header("Authorization", "Bearer fan")
                            .contentType("application/json").content("{\"orderIds\":" + ids + "}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post(path).header("Authorization", "Bearer fan")
                        .contentType("application/json").content("{\"orderIds\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void fanCanOpenOwnOrderButNotAnotherUsersOrder() throws Exception {
        OrderEntity order = new OrderEntity();
        order.setUserId(1L);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        SupportConversation conversation = new SupportConversation();
        conversation.setId(5L);
        conversation.setOrderId(10L);
        conversation.setFanId(1L);
        when(conversations.findByOrderId(10L)).thenReturn(Optional.of(conversation));

        mvc.perform(post("/api/support/orders/10/conversation").header("Authorization", "Bearer fan"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(5));
        mvc.perform(post("/api/support/orders/10/conversation").header("Authorization", "Bearer other"))
                .andExpect(status().isForbidden());
    }

    @Test
    void onlyMerchantsCanViewMerchantConversations() throws Exception {
        mvc.perform(get("/api/support/conversations/merchant").header("Authorization", "Bearer fan"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/support/conversations/merchant").header("Authorization", "Bearer admin"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerAndOrderMerchantCanSendButOthersCannot() throws Exception {
        SupportConversation conversation = new SupportConversation();
        conversation.setId(5L);
        conversation.setFanId(1L);
        conversation.setOrderId(10L);
        OrderEntity order = new OrderEntity();
        order.setMerchantId(30L);
        MerchantEntity merchant = new MerchantEntity();
        merchant.setId(30L);
        MerchantEntity otherMerchant = new MerchantEntity();
        otherMerchant.setId(40L);
        when(merchants.findByUserId(4L)).thenReturn(Optional.of(merchant));
        when(merchants.findByUserId(5L)).thenReturn(Optional.of(otherMerchant));
        when(orders.findById(10L)).thenReturn(Optional.of(order));
        when(conversations.findById(5L)).thenReturn(Optional.of(conversation));
        when(messages.save(any())).thenAnswer(i -> i.getArgument(0));
        String body = "{\"content\":\"你好\"}";
        mvc.perform(post("/api/support/conversations/5/messages").header("Authorization", "Bearer fan")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.senderRole").value("FAN"));
        mvc.perform(post("/api/support/conversations/5/messages").header("Authorization", "Bearer merchant")
                        .contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.senderRole").value("MERCHANT"));
        mvc.perform(post("/api/support/conversations/5/messages").header("Authorization", "Bearer other")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/support/conversations/5/messages").header("Authorization", "Bearer otherMerchant")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/support/conversations/5/messages").header("Authorization", "Bearer admin")
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden());
    }
}
