package com.album.last.activity;

import com.album.last.activity.controller.AdminActivityRepairPlanController;
import com.album.last.activity.service.ActivityRepairPlanService;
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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = AdminActivityRepairPlanController.class)
@Import({SecurityConfig.class, TokenAuthenticationFilter.class, ObjectMapper.class})
class AdminActivityRepairPlanControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean TokenService tokens;
    @MockitoBean com.album.last.auth.AuthenticationRateLimiter rateLimiter;
    @MockitoBean ActivityRepairPlanService plans;
    private static final String URL = "/api/admin/activities/4/repair-plan";
    @BeforeEach
    void authentication() {
        when(tokens.extractToken(anyString())).thenAnswer(i -> i.<String>getArgument(0).substring(7));
        when(tokens.findLoginUser("admin")).thenReturn(Optional.of(new LoginUser(1L, "admin", UserRole.ADMIN)));
        when(tokens.findLoginUser("fan")).thenReturn(Optional.of(new LoginUser(12L, "fan", UserRole.FAN)));
        when(tokens.findLoginUser("merchant")).thenReturn(Optional.of(new LoginUser(3L, "merchant", UserRole.MERCHANT)));
    }
    @Test
    void onlyAdminsMayReadPlan() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header("Authorization", "Bearer fan")).andExpect(status().isForbidden());
        mvc.perform(get(URL).header("Authorization", "Bearer merchant")).andExpect(status().isForbidden());
        verifyNoInteractions(plans);
    }
    @Test
    void planIsExplicitlyReadOnlyAndNotCacheable() throws Exception {
        when(plans.generate(any(), eq(4L))).thenReturn(new ActivityRepairPlanService.RepairPlan(
                4L, "测试活动", true, null, "REVIEW_REQUIRED", false, List.of(), null, null, List.of(), List.of()));
        mvc.perform(get(URL).header("Authorization", "Bearer admin"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.activityId").value(4))
                .andExpect(jsonPath("$.data.executable").value(false));
        verify(plans).generate(argThat(u -> u.getId().equals(1L) && u.getRole() == UserRole.ADMIN), eq(4L));
    }
    @Test
    void unavailableSnapshotReturns503() throws Exception {
        when(plans.generate(any(), eq(4L))).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Redis 暂时不可用"));
        mvc.perform(get(URL).header("Authorization", "Bearer admin")).andExpect(status().isServiceUnavailable());
    }
}
