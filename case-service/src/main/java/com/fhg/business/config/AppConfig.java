package com.fhg.business.config;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.OptimisticLockerInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.security.TenantContext;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.StringValue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
public class AppConfig {

    @Bean
    public Jackson2JsonMessageConverter jackson2JsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public TopicExchange analyzeExchange() {
        return new TopicExchange("ecg.analyze.exchange");
    }

    @Bean
    public Queue analyzeQueue() {
        return new Queue("ecg.analyze.queue", true);
    }

    @Bean
    public Binding analyzeBinding(Queue analyzeQueue, TopicExchange analyzeExchange) {
        return BindingBuilder.bind(analyzeQueue).to(analyzeExchange).with("ecg.analyze.routing.#");
    }

    @Bean(name = "analyzeTaskExecutor")
    public TaskExecutor analyzeTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(8);
        executor.setMaxPoolSize(32);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("analyze-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    @Bean(name = "queryTaskExecutor")
    public TaskExecutor queryTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("query-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    @Bean
    public Cache<String, AnalyzeResponse> analyzeLocalCache(
            @Value("${app.cache.local.expire-seconds:120}") long expireSeconds,
            @Value("${app.cache.local.max-size:2000}") long maxSize
    ) {
        return Caffeine.newBuilder()
                .maximumSize(maxSize)
                .expireAfterWrite(Duration.ofSeconds(expireSeconds))
                .build();
    }

    /**
     * RabbitMQ publisher confirm 回调：broker 未确认（NACK）时记录错误日志，
     * 与发送侧重试、QUEUED/FAILED 状态落库共同构成发送侧可靠性闭环
     */
    @Bean
    public org.springframework.boot.ApplicationRunner rabbitConfirmCallback(
            org.springframework.amqp.rabbit.core.RabbitTemplate rabbitTemplate) {
        return args -> rabbitTemplate.setConfirmCallback((correlationData, ack, cause) -> {
            if (!ack) {
                org.slf4j.LoggerFactory.getLogger(AppConfig.class)
                        .error("RabbitMQ publisher confirm NACK: correlationData={}, cause={}", correlationData, cause);
            }
        });
    }

    private static final Set<String> IGNORE_TABLES = new HashSet<>(Arrays.asList(
            "tenant_quota",
            "sys_user",
            "sys_role",
            "sys_permission",
            "sys_role_permission",
            "sys_user_role",
            "ecg_case_result",
            "ecg_case_signal",
            "ecg_advice",
            "ecg_follow_up",
            "ecg_followup",
            "ecg_feedback"
    ));

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        
        TenantLineInnerInterceptor tenantInterceptor = new TenantLineInnerInterceptor(new TenantLineHandler() {
            @Override
            public Expression getTenantId() {
                String tenantId = TenantContext.getTenantId();
                return new StringValue(tenantId != null ? tenantId : "DEFAULT");
            }

            @Override
            public boolean ignoreTable(String tableName) {
                return IGNORE_TABLES.contains(tableName.toLowerCase());
            }
        });
        
        interceptor.addInnerInterceptor(tenantInterceptor);
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        return interceptor;
    }
}
