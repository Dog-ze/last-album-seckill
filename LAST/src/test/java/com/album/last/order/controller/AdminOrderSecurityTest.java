package com.album.last.order.controller;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.config.SecurityConfig;
import com.album.last.config.TokenAuthenticationFilter;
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

@WebMvcTest(controllers = AdminOrderController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class AdminOrderSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokenService;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean AdminOrderController controller;

    @Test
    void onlyAdminCanAccessOrders() throws Exception {
        when(tokenService.extractToken(anyString())).thenAnswer(i -> i.<String>getArgument(0).substring(7));
        when(tokenService.findLoginUser("admin")).thenReturn(Optional.of(new LoginUser(1L, "admin", UserRole.ADMIN)));
        when(tokenService.findLoginUser("merchant")).thenReturn(Optional.of(new LoginUser(2L, "merchant", UserRole.MERCHANT)));
        when(tokenService.findLoginUser("fan")).thenReturn(Optional.of(new LoginUser(3L, "fan", UserRole.FAN)));
        mvc.perform(get("/api/admin/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/orders").header("Authorization", "Bearer merchant")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/orders").header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
        verifyNoInteractions(controller);
        mvc.perform(get("/api/admin/orders").header("Authorization", "Bearer admin")).andExpect(status().isOk());
        verify(controller).searchOrders(null, null, null, null, null, 0, 20);
    }
}
