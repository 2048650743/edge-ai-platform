package com.fhg.business.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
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
                // Check if tenant ID is passed via header from other microservices
                String tenantIdFromHeader = request.getHeader("X-Tenant-Id");
                if (tenantIdFromHeader != null && !tenantIdFromHeader.isBlank()) {
                    logger.debug("Tenant ID from X-Tenant-Id header: {}", tenantIdFromHeader);
                    TenantContext.setTenantId(tenantIdFromHeader);
                } else {
                    // For internal service calls without JWT and without tenant header, set default tenant to GLOBAL
                    logger.debug("No Authorization header found, setting TenantContext to GLOBAL");
                    TenantContext.setTenantId("GLOBAL");
                }
                filterChain.doFilter(request, response);
                return;
            }

            jwt = authHeader.substring(7);
            try {
                // 始终从 JWT 中提取租户 ID（无论 token 是否在 Redis 中）
                // 这样 /api/cases/** 等 public 端点也能获得正确的租户上下文
                if (jwtUtils.isTokenValid(jwt)) {
                    String tenantId = jwtUtils.extractTenantId(jwt);
                    tenantId = tenantId == null ? "DEFAULT" : tenantId;
                    TenantContext.setTenantId(tenantId);
                    logger.debug("Setting TenantContext to {} from JWT", tenantId);
                }

                username = jwtUtils.extractUsername(jwt);

                if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    UserDetails userDetails = this.userDetailsService.loadUserByUsername(username);

                    boolean tokenInRedis = Boolean.TRUE.equals(redisTemplate.hasKey(TOKEN_PREFIX + jwt));
                    if (tokenInRedis) {
                        logger.debug("Setting full authentication for username: {}", username);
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
                logger.debug("JWT authentication/tenant extraction failed", e);
            }

            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
