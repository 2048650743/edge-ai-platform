package com.fhg.analytics.client;

import com.fhg.analytics.dto.UserInfoResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Auth Service Feign 客户端
 * 用于调用 auth-service 的用户查询接口
 */
@FeignClient(name = "auth-service", url = "${auth.service.url:http://auth-service:8082}")
public interface AuthServiceClient {
    
    /**
     * 根据用户名查询用户信息
     */
    @GetMapping("/api/auth/users/username/{username}")
    UserInfoResponse getUserByUsername(@PathVariable String username);
    
    /**
     * 根据用户ID查询用户信息
     */
    @GetMapping("/api/auth/users/id/{userId}")
    UserInfoResponse getUserById(@PathVariable Long userId);
    
    /**
     * 检查用户是否存在
     */
    @GetMapping("/api/auth/users/exists/{userId}")
    java.util.Map<String, Boolean> userExists(@PathVariable Long userId);
}
