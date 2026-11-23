package com.album.last.notification;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.config.SecurityConfig;
import com.album.last.config.TokenAuthenticationFilter;
import com.album.last.notification.controller.FanMessageReadController;
import com.album.last.notification.service.FanNotificationService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(FanMessageReadController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class FanMessageReadControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokens;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean FanNotificationService service;

    @Test
    void authenticatedFanReceivesUpdatedCounts() throws Exception {
        LoginUser fan = new LoginUser(42L, "fan", UserRole.FAN);
        when(tokens.extractToken(anyString())).thenReturn("fan-token");
        when(tokens.findLoginUser("fan-token")).thenReturn(Optional.of(fan));
        when(service.markAllMessagesRead(fan)).thenReturn(new FanNotificationService.ReadAllResult(2, 3));
        mvc.perform(post("/api/fan/messages/read-all").header("Authorization", "Bearer fan-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.notificationCount").value(2))
                .andExpect(jsonPath("$.data.supportMessageCount").value(3));
    }

    @Test
    void anonymousRequestCannotTriggerUpdates() throws Exception {
        mvc.perform(post("/api/fan/messages/read-all")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
