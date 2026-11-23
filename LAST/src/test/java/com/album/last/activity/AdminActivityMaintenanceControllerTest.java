package com.album.last.activity;

import com.album.last.activity.controller.AdminActivityMaintenanceController;
import com.album.last.activity.service.ActivityMaintenanceService;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AdminActivityMaintenanceController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class AdminActivityMaintenanceControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokenService;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean ActivityMaintenanceService service;
    private static final String URL = "/api/admin/activities/4/maintenance";

    @BeforeEach
    void tokens() {
        when(tokenService.extractToken(anyString())).thenAnswer(i -> i.<String>getArgument(0).substring(7));
        when(tokenService.findLoginUser("admin"))
                .thenReturn(Optional.of(new LoginUser(1L, "admin", UserRole.ADMIN)));
        when(tokenService.findLoginUser("fan"))
                .thenReturn(Optional.of(new LoginUser(12L, "fan", UserRole.FAN)));
        when(tokenService.findLoginUser("merchant"))
                .thenReturn(Optional.of(new LoginUser(3L, "merchant", UserRole.MERCHANT)));
    }

    @Test
    void anonymousAndNonAdminsCannotReadOrChangeMaintenance() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isUnauthorized());
        for (String role : new String[]{"fan", "merchant"}) {
            mvc.perform(get(URL).header("Authorization", "Bearer " + role)).andExpect(status().isForbidden());
            mvc.perform(post(URL).header("Authorization", "Bearer " + role)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void adminCanReadMaintenance() throws Exception {
        when(service.get(any(), eq(4L))).thenReturn(response(true));
        mvc.perform(get(URL).header("Authorization", "Bearer admin"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.maintenanceEnabled").value(true));
    }

    @Test
    void adminCanEnableAndDisableWithAuthenticatedIdentity() throws Exception {
        when(service.update(any(), eq(4L), eq(true), eq("检查库存"))).thenReturn(response(true));
        mvc.perform(post(URL).header("Authorization", "Bearer admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"reason\":\"检查库存\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.maintenanceEnabled").value(true));
        verify(service).update(argThat(u -> u.getId().equals(1L) && u.getRole() == UserRole.ADMIN),
                eq(4L), eq(true), eq("检查库存"));
        when(service.update(any(), eq(4L), eq(false), isNull())).thenReturn(response(false));
        mvc.perform(post(URL).header("Authorization", "Bearer admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.maintenanceEnabled").value(false));
    }

    @Test
    void enabledMustBeExplicitlyProvided() throws Exception {
        mvc.perform(post(URL).header("Authorization", "Bearer admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"检查库存\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void reasonLengthIsValidatedBeforeService() throws Exception {
        mvc.perform(post(URL).header("Authorization", "Bearer admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"reason\":\"" + "测".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private ActivityMaintenanceService.MaintenanceResponse response(boolean enabled) {
        return new ActivityMaintenanceService.MaintenanceResponse(4L, "测试活动", ActivityStatus.PUBLISHED,
                enabled, enabled ? "检查库存" : null, null, 1L);
    }
}
