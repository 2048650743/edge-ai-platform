package com.fhg.report.client;

import com.fhg.report.security.TenantContext;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 出站统一携带服务间内部令牌：
 * - auth-service 的 /api/auth/users/** 已收紧为需认证，CustomUserDetailsService
 *   在 JWT 校验时匿名查询用户会 401，必须凭内部令牌（ROLE_INTERNAL）调用
 * - 转发当前租户上下文，让 case-service 按租户隔离返回数据
 */
@Configuration
public class FeignInternalTokenConfig {

    @Bean
    public RequestInterceptor internalTokenInterceptor(
            @Value("${app.security.internal-token}") String internalToken) {
        return template -> {
            if (internalToken != null && !internalToken.isBlank()) {
                template.header("X-Internal-Token", internalToken);
            }
            String tenantId = TenantContext.getTenantId();
            if (tenantId != null && !tenantId.isBlank()) {
                template.header("X-Tenant-Id", tenantId);
            }
        };
    }
}
