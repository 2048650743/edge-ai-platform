package com.fhg.business.config;

import feign.RequestInterceptor;
import feign.Retryer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * Feign 配置：重试策略 + 服务间内部令牌注入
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
     * 服务间调用统一注入内部令牌（如 ai-inference-service 的入站校验），
     * 网关已剥离外部伪造值，令牌仅在内网可信
     */
    @Bean
    public RequestInterceptor internalTokenInterceptor(
            @Value("${app.security.internal-token:dev-internal-token-2026}") String internalToken) {
        return template -> template.header("X-Internal-Token", internalToken);
    }
}
