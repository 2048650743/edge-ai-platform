package com.fhg.analytics.security;

import com.fhg.analytics.client.PermissionServiceClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class DynamicPermissionService {
    
    private static final String PERMISSION_CACHE_PREFIX = "api:permission:";
    private static final String ROLE_PERMISSION_CACHE_PREFIX = "role:permission:";
    private static final long CACHE_DURATION = 3600; // 1小时缓存
    
    private final PermissionServiceClient permissionServiceClient;
    private final StringRedisTemplate redisTemplate;
    
    public DynamicPermissionService(PermissionServiceClient permissionServiceClient,
                                   StringRedisTemplate redisTemplate) {
        this.permissionServiceClient = permissionServiceClient;
        this.redisTemplate = redisTemplate;
    }
    
    
    public boolean hasPermission(String apiPath, String httpMethod, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            log.warn("User is not authenticated");
            return false;
        }
        
        try {
            // 获取该API所需的权限代码
            String requiredPermission = getRequiredPermission(apiPath, httpMethod);
            if (requiredPermission == null) {
                log.debug("No permission configured for {} {}, allowing access", httpMethod, apiPath);
                return true;  // 未配置的接口默认允许访问
            }
            
            // 获取用户的所有权限
            Collection<String> userPermissions = getUserPermissions(authentication);
            
            boolean hasPermission = userPermissions.contains(requiredPermission);
            log.info("User '{}' access check for {} {}: {} (required: {})",
                authentication.getName(), httpMethod, apiPath,
                hasPermission ? "GRANTED" : "DENIED", requiredPermission);
            
            return hasPermission;
        } catch (Exception e) {
            log.error("Error checking permission for {} {}", httpMethod, apiPath, e);
            return false;
        }
    }
    
    /**
     * 获取API所需的权限代码 - 从 auth-service 远程查询
     */
    private String getRequiredPermission(String path, String method) {
        String cacheKey = PERMISSION_CACHE_PREFIX + method + ":" + path;
        
        // 尝试从缓存获取
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                log.debug("Cache hit for permission of {} {}", method, path);
                return "NONE".equals(cached) ? null : cached;
            }
        } catch (Exception e) {
            log.debug("Cache read failed: {}", e.getMessage());
        }
        
        // 从 auth-service 远程查询
        try {
            Map<String, Object> response = permissionServiceClient.getApiPermission(path, method);
            String permission = (String) response.get("requiredPermission");
            
            // 缓存结果
            try {
                redisTemplate.opsForValue().set(cacheKey, 
                    permission != null ? permission : "NONE", 
                    CACHE_DURATION, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.debug("Cache write failed: {}", e.getMessage());
            }
            
            return permission;
        } catch (Exception e) {
            log.error("Error querying permission from auth-service for {} {}", method, path, e);
            return null;
        }
    }
    
    /**
     * 获取用户的所有权限代码
     */
    private Collection<String> getUserPermissions(Authentication authentication) {
        Set<String> permissions = new HashSet<>();
        
        // 从GrantedAuthority中提取角色
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String auth = authority.getAuthority();
            
            // 处理ROLE_开头的角色
            if (auth.startsWith("ROLE_")) {
                String roleKey = auth.substring(5); // 移除"ROLE_"前缀
                Collection<String> rolePerms = getRolePermissions(roleKey);
                permissions.addAll(rolePerms);
                log.debug("User '{}' has role: {} with permissions: {}", 
                    authentication.getName(), roleKey, rolePerms);
            }
        }
        
        return permissions;
    }
    
    /**
     * 获取某个角色的权限（带缓存）- 从 auth-service 远程查询
     */
    private Collection<String> getRolePermissions(String roleKey) {
        String cacheKey = ROLE_PERMISSION_CACHE_PREFIX + roleKey;
        
        try {
            // 尝试从缓存获取
            Set<String> cached = redisTemplate.opsForSet().members(cacheKey);
            if (cached != null && !cached.isEmpty()) {
                log.debug("Cache hit for role permissions: {}", roleKey);
                return cached;
            }
        } catch (Exception e) {
            log.debug("Cache read failed: {}", e.getMessage());
        }
        
        // 从 auth-service 远程查询
        try {
            Map<String, Object> response = permissionServiceClient.getRolePermissions(roleKey);
            @SuppressWarnings("unchecked")
            List<String> permissions = (List<String>) response.get("permissions");
            
            // 缓存结果
            if (permissions != null && !permissions.isEmpty()) {
                try {
                    redisTemplate.opsForSet().add(cacheKey, 
                        permissions.toArray(new String[0]));
                    redisTemplate.expire(cacheKey, CACHE_DURATION, TimeUnit.SECONDS);
                } catch (Exception e) {
                    log.debug("Cache write failed: {}", e.getMessage());
                }
                return permissions;
            }
            
            return new HashSet<>();
        } catch (Exception e) {
            log.error("Error querying permissions for role: {}", roleKey, e);
            return new HashSet<>();
        }
    }
}
