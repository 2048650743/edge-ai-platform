package com.fhg.analytics.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger logger = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String TOKEN_PREFIX = "auth:token:";

    private final JwtUtils jwtUtils;
    private final UserDetailsService userDetailsService;
    private final StringRedisTemplate redisTemplate;

    /** 服务间内部令牌（未配置时为空：内部调用将无法通过鉴权） */
    @Value("${app.security.internal-token:}")
    private String internalToken;

    public JwtAuthenticationFilter(
            JwtUtils jwtUtils,
            UserDetailsService userDetailsService,
            StringRedisTemplate redisTemplate
    ) {
        this.jwtUtils = jwtUtils;
        this.userDetailsService = userDetailsService;
        this.redisTemplate = redisTemplate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            final String authHeader = request.getHeader("Authorization");
            final String jwt;
            final String username;

            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                // 服务间内部调用：凭 X-Internal-Token 认证，租户来自网关注入的 X-Tenant-Id
                String internalTokenHeader = request.getHeader("X-Internal-Token");
                if (internalTokenHeader != null && !internalToken.isBlank()
                        && internalToken.equals(internalTokenHeader)) {
                    String tenantId = request.getHeader("X-Tenant-Id");
                    TenantContext.setTenantId(tenantId == null || tenantId.isBlank() ? "GLOBAL" : tenantId);
                    UsernamePasswordAuthenticationToken internalAuth = new UsernamePasswordAuthenticationToken(
                            "internal-service", null,
                            java.util.List.of(new SimpleGrantedAuthority("ROLE_INTERNAL")));
                    internalAuth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(internalAuth);
                    filterChain.doFilter(request, response);
                    return;
                }
                // 既无 JWT 也无内部令牌：不设置身份/租户，由 Spring Security 返回 401
                filterChain.doFilter(request, response);
                return;
            }

            jwt = authHeader.substring(7);
            try {
                username = jwtUtils.extractUsername(jwt);

                if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    UserDetails userDetails = this.userDetailsService.loadUserByUsername(username);

                    boolean tokenInRedis = Boolean.TRUE.equals(redisTemplate.hasKey(TOKEN_PREFIX + jwt));
                    if (jwtUtils.isTokenValid(jwt) && tokenInRedis) {
                        String tenantId = jwtUtils.extractTenantId(jwt);
                        tenantId = tenantId == null ? "DEFAULT" : tenantId;
                        logger.debug("Setting TenantContext to {} for username: {}", tenantId, username);
                        TenantContext.setTenantId(tenantId);
                        UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                userDetails,
                                null,
                                userDetails.getAuthorities()
                        );
                        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    }
                }
            } catch (Exception e) {
                logger.debug("JWT authentication failed", e);
            }

            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
