package com.fhg.business.security;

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
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Logger logger = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String TOKEN_PREFIX = "auth:token:";
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
    private static final String TENANT_HEADER = "X-Tenant-Id";

    private final JwtUtils jwtUtils;
    private final UserDetailsService userDetailsService;
    private final StringRedisTemplate redisTemplate;
    private final String internalToken;

    public JwtAuthenticationFilter(
            JwtUtils jwtUtils,
            UserDetailsService userDetailsService,
            StringRedisTemplate redisTemplate,
            // 服务间内部令牌：网关已剥离外部伪造值，仅容器网络内可信；
            // 默认值仅用于本地开发，生产必须通过环境变量注入
            @Value("${app.security.internal-token:dev-internal-token-2026}") String internalToken
    ) {
        this.jwtUtils = jwtUtils;
        this.userDetailsService = userDetailsService;
        this.redisTemplate = redisTemplate;
        this.internalToken = internalToken;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            final String authHeader = request.getHeader("Authorization");

            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                handleInternalServiceCall(request);
                filterChain.doFilter(request, response);
                return;
            }

            String jwt = authHeader.substring(7);
            try {
                String username = jwtUtils.extractUsername(jwt);

                if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                    // 登出撤销防线：租户上下文与认证都要求 token 仍在 Redis 白名单中，
                    // 已撤销 token 即使签名有效也不能再携带租户身份访问数据
                    boolean tokenInRedis = Boolean.TRUE.equals(redisTemplate.hasKey(TOKEN_PREFIX + jwt));

                    if (tokenInRedis && jwtUtils.isTokenValid(jwt)) {
                        String tenantId = jwtUtils.extractTenantId(jwt);
                        TenantContext.setTenantId(tenantId == null ? "DEFAULT" : tenantId);

                        UserDetails userDetails = this.userDetailsService.loadUserByUsername(username);
                        UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                userDetails,
                                null,
                                userDetails.getAuthorities()
                        );
                        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authToken);
                    } else {
                        logger.debug("JWT rejected (revoked or expired): username={}", username);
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

    /**
     * 无用户 JWT 时的服务间调用处理：仅当内部令牌匹配时才信任 X-Tenant-Id 并建立内部认证，
     * 匿名请求不再默认 GLOBAL 租户（收紧后被 authenticated() 拦截为 401）
     */
    private void handleInternalServiceCall(HttpServletRequest request) {
        String providedToken = request.getHeader(INTERNAL_TOKEN_HEADER);
        if (providedToken == null || !providedToken.equals(internalToken)) {
            return;
        }
        String tenantId = request.getHeader(TENANT_HEADER);
        // 无租户头时按平台级视角（GLOBAL）处理：内部调用由内部令牌保证可信，
        // 与 review-service 的内部调用分支保持一致。
        // 此前留空会让 AppConfig#getTenantId() 兜底成 DEFAULT，查询落到不存在的租户、
        // 随后触发自动建档并撞 sys_patient 唯一键，表现为 500（agent 的 query_patient_info 即此原因）。
        TenantContext.setTenantId(tenantId == null || tenantId.isBlank() ? "GLOBAL" : tenantId);
        UsernamePasswordAuthenticationToken internalAuth = new UsernamePasswordAuthenticationToken(
                "INTERNAL_SERVICE",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_INTERNAL"))
        );
        internalAuth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(internalAuth);
        logger.debug("Internal service call authenticated: tenantId={}", tenantId);
    }
}
