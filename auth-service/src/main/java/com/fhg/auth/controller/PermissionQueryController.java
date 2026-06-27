package com.fhg.auth.controller;

import com.fhg.auth.service.PermissionQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限查询控制器
 * 提供给其他微服务调用的权限查询 API
 * 无需认证（跳过 JWT 验证）
 */
@RestController
@RequestMapping("/api/auth/permissions")
public class PermissionQueryController {
    private static final Logger logger = LoggerFactory.getLogger(PermissionQueryController.class);

    private final PermissionQueryService permissionQueryService;

    public PermissionQueryController(PermissionQueryService permissionQueryService) {
        this.permissionQueryService = permissionQueryService;
    }

    /**
     * 查询 API 所需权限
     * 
     * @param apiPath API 路径，例如 /api/cases/history
     * @param httpMethod HTTP 方法，例如 GET、POST
     * @return API 所需的权限代码，如果不需要权限则返回 null
     */
    @GetMapping("/api-permission")
    public ResponseEntity<?> getApiPermission(
            @RequestParam String apiPath,
            @RequestParam String httpMethod
    ) {
        logger.info("Query permission for {} {}", httpMethod, apiPath);
        
        String permission = permissionQueryService.getPermissionForApi(apiPath, httpMethod);
        
        Map<String, Object> response = new HashMap<>();
        response.put("apiPath", apiPath);
        response.put("httpMethod", httpMethod);
        response.put("requiredPermission", permission);
        
        return ResponseEntity.ok(response);
    }

    /**
     * 查询角色的所有权限
     * 
     * @param roleKey 角色 Key，例如 ADMIN、DOCTOR
     * @return 该角色的所有权限代码列表
     */
    @GetMapping("/role-permissions")
    public ResponseEntity<?> getRolePermissions(@RequestParam String roleKey) {
        logger.info("Query permissions for role: {}", roleKey);
        
        List<String> permissions = permissionQueryService.getPermissionsByRole(roleKey);
        
        Map<String, Object> response = new HashMap<>();
        response.put("roleKey", roleKey);
        response.put("permissions", permissions);
        
        return ResponseEntity.ok(response);
    }
}
