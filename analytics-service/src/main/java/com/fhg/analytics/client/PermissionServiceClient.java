package com.fhg.analytics.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * 权限服务 Feign 客户端
 */
@FeignClient(name = "auth-service", url = "${auth.service.url:http://auth-service:8082}")
public interface PermissionServiceClient {
    
    @GetMapping("/api/auth/permissions/api-permission")
    Map<String, Object> getApiPermission(
        @RequestParam String apiPath, 
        @RequestParam String httpMethod
    );
    
    @GetMapping("/api/auth/permissions/role-permissions")
    Map<String, Object> getRolePermissions(@RequestParam String roleKey);
}
