package com.album.last.config;
import com.album.last.auth.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class AuthenticationFailureTest {
    @Test void datastoreOutageReturns503InsteadOf401() throws Exception {
        SecurityContextHolder.clearContext();
        var tokens=mock(TokenService.class); var limiter=mock(AuthenticationRateLimiter.class);
        when(tokens.extractToken("Bearer valid")).thenReturn("valid");
        when(tokens.findLoginUser("valid")).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"));
        var request=new MockHttpServletRequest("GET","/api/orders"); request.addHeader("Authorization","Bearer valid");
        var response=new MockHttpServletResponse(); var chain=mock(jakarta.servlet.FilterChain.class);
        new TokenAuthenticationFilter(tokens,limiter).doFilter(request,response,chain);
        assertEquals(503,response.getStatus()); verifyNoInteractions(chain);
    }
    @Test void rateLimitHasRetryAfterAndDoesNotAuthenticate() throws Exception {
        var tokens=mock(TokenService.class); var limiter=mock(AuthenticationRateLimiter.class);
        var request=new MockHttpServletRequest("POST","/api/auth/login"); request.setServletPath("/api/auth/login");
        var response=new MockHttpServletResponse(); var chain=mock(jakarta.servlet.FilterChain.class);
        new TokenAuthenticationFilter(tokens,limiter).doFilter(request,response,chain);
        assertEquals(429,response.getStatus()); assertEquals("60",response.getHeader("Retry-After")); verifyNoInteractions(tokens,chain);
    }
}
