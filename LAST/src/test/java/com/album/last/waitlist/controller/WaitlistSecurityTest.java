package com.album.last.waitlist.controller;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import com.album.last.config.SecurityConfig;
import com.album.last.config.TokenAuthenticationFilter;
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

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AdminWaitlistController.class, MerchantWaitlistController.class, AdminFollowupInspectionController.class})
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class WaitlistSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokenService;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean AdminWaitlistController adminController;
    @MockitoBean MerchantWaitlistController merchantController;
    @MockitoBean AdminFollowupInspectionController inspectionController;

    @BeforeEach
    void tokens() {
        org.mockito.Mockito.lenient().when(tokenService.extractToken(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> invocation.<String>getArgument(0).substring(7));
        org.mockito.Mockito.lenient().when(tokenService.findLoginUser("merchant"))
                .thenReturn(Optional.of(new LoginUser(1L, "merchant", UserRole.MERCHANT)));
        org.mockito.Mockito.lenient().when(tokenService.findLoginUser("fan"))
                .thenReturn(Optional.of(new LoginUser(2L, "fan", UserRole.FAN)));
        org.mockito.Mockito.lenient().when(tokenService.findLoginUser("admin"))
                .thenReturn(Optional.of(new LoginUser(3L, "admin", UserRole.ADMIN)));
    }

    @Test
    void onlyAdminCanReachAdminWaitlist() throws Exception {
        mvc.perform(get("/api/admin/waitlist/entries")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/waitlist/entries").header("Authorization", "Bearer merchant")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/waitlist/entries").header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/waitlist/entries").header("Authorization", "Bearer admin")).andExpect(status().isOk());
    }

    @Test
    void fanCannotReachMerchantWaitlist() throws Exception {
        mvc.perform(get("/api/merchant/waitlist/entries").param("activityId", "3")
                .header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
    }

    @Test
    void onlyAdminCanInspectFollowupTasks() throws Exception {
        String path = "/api/admin/waitlist/records/53/inspection";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer merchant")).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer admin")).andExpect(status().isOk());
    }
}
