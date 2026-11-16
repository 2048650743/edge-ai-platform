package com.fhg.analytics.client;

import com.fhg.analytics.security.TenantContext;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 出站统一携带服务间内部令牌：
 * - case-service / auth-service 凭 X-Internal-Token 识别内部调用（ROLE_INTERNAL），
 *   否则匿名调用会被 authenticated() 拦截为 401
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
