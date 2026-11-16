package com.fhg.review.config;

import feign.RequestInterceptor;
import feign.Retryer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * Feign 配置：重试策略 + 服务间内部令牌注入
 *
 * <p>与 case-service 的 FeignConfig 保持一致。缺少该拦截器时，本服务调用
 * auth-service 的内部端点（/api/auth/users/**、/api/auth/permissions/**）会被
 * 鉴权链直接拒绝（403），表现为复核查询/保存一律 403。
 */
@Configuration
public class FeignConfig {

    @Bean
    public Retryer feignRetryer() {
        return new Retryer.Default(100, SECONDS.toMillis(1), 3);
    }

    /**
     * 服务间调用统一注入内部令牌，网关已剥离外部伪造值，令牌仅在内网可信
     */
    @Bean
    public RequestInterceptor internalTokenInterceptor(
            @Value("${app.security.internal-token}") String internalToken) {
        return template -> template.header("X-Internal-Token", internalToken);
    }
}
