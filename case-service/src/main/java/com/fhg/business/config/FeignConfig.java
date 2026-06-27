package com.fhg.business.config;

import feign.Retryer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * Feign 重试配置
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
}
