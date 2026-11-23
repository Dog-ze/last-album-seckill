package com.album.last.support.controller;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.config.SecurityConfig;
import com.album.last.config.TokenAuthenticationFilter;
import com.album.last.support.service.MerchantSupportOrderService;
import com.album.last.user.UserRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MerchantSupportOrderController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class MerchantSupportOrderControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokens;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean MerchantSupportOrderService service;

    @Test void endpointRequiresLoginAndMerchantRole() throws Exception {
        when(tokens.extractToken(anyString())).thenReturn("fan");
        when(tokens.findLoginUser("fan")).thenReturn(Optional.of(new LoginUser(1L, "fan", UserRole.FAN)));
        mvc.perform(get("/api/merchant/support/conversations/5/order")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/merchant/support/conversations/5/order").header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
}
