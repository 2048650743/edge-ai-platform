package com.fhg.business.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 权限服务 Feign 客户端
 * 用于调用 auth-service 的权限查询接口
 * 供微服务远程查询权限信息
 */
@FeignClient(name = "auth-service", url = "${auth.service.url:http://auth-service:8082}")
public interface PermissionServiceClient {
    
    /**
     * 查询 API 所需权限
     */
    @GetMapping("/api/auth/permissions/api-permission")
    Map<String, Object> getApiPermission(
        @RequestParam String apiPath, 
        @RequestParam String httpMethod
    );
    
    /**
     * 查询角色的所有权限
     */
    @GetMapping("/api/auth/permissions/role-permissions")
    Map<String, Object> getRolePermissions(@RequestParam String roleKey);
}
