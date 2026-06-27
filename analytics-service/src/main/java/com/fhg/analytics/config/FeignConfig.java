package com.fhg.analytics.config;

import com.fhg.analytics.security.TenantContext;
import feign.RequestInterceptor;
import feign.Retryer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * Feign 配置 - 包含重试和租户信息传递
 */
@Configuration
public class FeignConfig {

    /**
     * 配置 Feign 重试策略
     * - 初始重试间隔: 100ms
     * - 最大重试间隔: 1000ms
     * - 最大重试次数: 3
     */
    @Bean
    public Retryer feignRetryer() {
        return new Retryer.Default(100, SECONDS.toMillis(1), 3);
    }

    /**
     * Feign 请求拦截器 - 传递租户信息到下游服务
     */
    @Bean
    public RequestInterceptor tenantRequestInterceptor() {
        return requestTemplate -> {
            String tenantId = TenantContext.getTenantId();
            if (tenantId != null && !tenantId.isBlank()) {
                requestTemplate.header("X-Tenant-Id", tenantId);
            }
        };
    }
}
