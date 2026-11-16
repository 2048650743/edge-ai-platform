package com.fhg.gateway.filter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 可信头治理：统一剥离外部伪造的租户 / 内部令牌头，并对 agent-service 路由注入可信内部令牌。
 *
 * 背景：原实现用 default-filters 的 RemoveRequestHeader=X-Internal-Token 剥离伪造值，
 * 同时在 agent 路由上用 SetRequestHeader 注入可信值。但 Spring Cloud Gateway 的
 * default-filters 会追加在路由过滤器之后执行 —— Remove 在 Set 之后把注入值又剥掉了，
 * 导致经网关访问 /api/agent/**（含 /ws/agent/** 握手）恒定 401。
 *
 * 本过滤器以固定顺序在路由过滤器之前一次性完成两件事：
 *   1) 无条件移除客户端携带的 X-Internal-Token / X-Tenant-Id（不可被外部伪造）；
 *   2) 仅对 /api/agent/** 与 /ws/agent/** 注入网关持有的 INTERNAL_TOKEN。
 *
 * 等价语义、顺序确定、可测试。取代 application.yml 中上述两段 filter 配置。
 */
@Component
public class TrustedHeaderFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(TrustedHeaderFilter.class);

    private static final String HEADER_INTERNAL_TOKEN = "X-Internal-Token";
    private static final String HEADER_TENANT_ID = "X-Tenant-Id";

    @Value("${INTERNAL_TOKEN:}")
    private String internalToken;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        boolean agentRoute = path.startsWith("/api/agent/") || path.startsWith("/ws/agent/");

        ServerHttpRequest.Builder builder = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HEADER_INTERNAL_TOKEN);
                    headers.remove(HEADER_TENANT_ID);
                    if (agentRoute && internalToken != null && !internalToken.isEmpty()) {
                        headers.set(HEADER_INTERNAL_TOKEN, internalToken);
                    }
                });

        if (agentRoute && (internalToken == null || internalToken.isEmpty())) {
            log.warn("INTERNAL_TOKEN 未配置，agent 路由将被下游拒绝：{}", path);
        }

        return chain.filter(exchange.mutate().request(builder.build()).build());
    }

    @Override
    public int getOrder() {
        // 在路由过滤器（默认顺序 0~1000 区间）之前执行，确保注入的头不会被后续过滤器覆盖/剥离
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }
}
