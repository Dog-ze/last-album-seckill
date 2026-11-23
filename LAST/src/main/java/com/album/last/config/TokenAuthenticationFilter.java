package com.album.last.config;

import com.album.last.auth.LoginUser;
import com.album.last.auth.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@lombok.extern.slf4j.Slf4j
@Component
@AllArgsConstructor
public class TokenAuthenticationFilter extends OncePerRequestFilter {

    private final TokenService tokenService;
    private final com.album.last.auth.AuthenticationRateLimiter rateLimiter;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String path = request.getServletPath();
        if ("POST".equals(request.getMethod()) && ("/api/auth/login".equals(path) || "/api/auth/register".equals(path) || "/api/merchant-onboarding/apply".equals(path))) {
            try {
                if (!rateLimiter.allow(request.getRemoteAddr())) {
                    response.setStatus(429);
                    response.setHeader("Retry-After", "60");
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"code\":429,\"message\":\"操作过于频繁，请稍后重试\"}");
                    log.warn("Authentication request rate exceeded");
                    return;
                }
            } catch (org.springframework.dao.DataAccessException failure) {
                log.error("Authentication rate limit unavailable", failure);
                response.setStatus(503);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":503,\"message\":\"登录服务暂时不可用\"}");
                return;
            }
        }
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        String token = tokenService.extractToken(authorization);

        if (token != null
                && SecurityContextHolder.getContext().getAuthentication() == null) {

            try {
                tokenService.findLoginUser(token).ifPresent(loginUser -> {
                    SimpleGrantedAuthority authority = new SimpleGrantedAuthority(
                            "ROLE_" + loginUser.getRole().name()
                    );

                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    loginUser,
                                    null,
                                    List.of(authority)
                            );

                    authentication.setDetails(
                            new WebAuthenticationDetailsSource().buildDetails(request)
                    );

                    SecurityContextHolder.getContext()
                            .setAuthentication(authentication);
                });
            } catch (org.springframework.dao.DataAccessException exception) {
                SecurityContextHolder.clearContext();
                log.error("Authentication storage unavailable", exception);
                response.setStatus(503);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"code\":503,\"message\":\"登录服务暂时不可用，请稍后重试\"}");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}