package com.fhg.business.security;

import com.fhg.business.client.PermissionServiceClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 动态权限检查服务
 * 从 auth-service 远程查询 API 所需的权限，以及用户角色的权限
 * 使用 Redis 缓存优化性能
 */
@Service
public class DynamicPermissionService {

    private static final Logger logger = LoggerFactory.getLogger(DynamicPermissionService.class);
    private static final String PERMISSION_CACHE_PREFIX = "api:permission:";
    private static final String ROLE_PERMISSION_CACHE_PREFIX = "role:permission:";
    private static final long CACHE_DURATION = 3600; // 1小时缓存

    @Autowired
    private PermissionServiceClient permissionServiceClient;

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    /**
     * 检查用户是否有权限访问该API
     * 
     * @param request HTTP请求
     * @param authentication 用户认证信息
     * @return 是否有权限
     */
    public boolean hasPermission(HttpServletRequest request, Authentication authentication) {
        // 如果认证为空或用户未认证，拒绝访问
        if (authentication == null || !authentication.isAuthenticated()) {
            logger.debug("User is not authenticated");
            return false;
        }

        String requestPath = request.getRequestURI();
        String httpMethod = request.getMethod();

        logger.debug("Checking permission for path: {} {}", httpMethod, requestPath);

        // 获取该API需要的权限
        String requiredPermission = getRequiredPermission(requestPath, httpMethod);
        
        if (requiredPermission == null) {
            // 如果API未配置权限，默认允许访问（或改为拒绝）
            logger.warn("No permission configured for {} {}", httpMethod, requestPath);
            return true; // 未配置的接口默认允许访问
        }

        // 获取用户的所有权限
        Collection<String> userPermissions = getUserPermissions(authentication);
        
        boolean hasPermission = userPermissions.contains(requiredPermission);
        logger.info("User {} permission check for {} {}: {} (required: {})", 
            authentication.getName(), httpMethod, requestPath, 
            hasPermission ? "ALLOWED" : "DENIED", requiredPermission);
        
        return hasPermission;
    }

    /**
     * 获取API所需的权限
     */
    private String getRequiredPermission(String path, String method) {
        if (permissionServiceClient == null) {
            logger.warn("PermissionServiceClient not available");
            return null;
        }

        // 尝试从缓存获取
        String cacheKey = PERMISSION_CACHE_PREFIX + method + ":" + path;
        if (redisTemplate != null) {
            try {
                String cached = redisTemplate.opsForValue().get(cacheKey);
                if (cached != null) {
                    logger.debug("Cache hit for {} {}", method, path);
                    return "NONE".equals(cached) ? null : cached;
                }
            } catch (Exception e) {
                logger.debug("Cache read failed: {}", e.getMessage());
            }
        }

        // 从 auth-service 远程查询
        try {
            Map<String, Object> response = permissionServiceClient.getApiPermission(path, method);
            String permission = (String) response.get("requiredPermission");
            
            // 缓存结果
            if (redisTemplate != null) {
                try {
                    redisTemplate.opsForValue().set(
                        cacheKey, 
                        permission != null ? permission : "NONE", 
                        CACHE_DURATION, 
                        TimeUnit.SECONDS
                    );
                } catch (Exception e) {
                    logger.debug("Cache write failed: {}", e.getMessage());
                }
            }

            return permission;
        } catch (Exception e) {
            logger.error("Error querying permission from auth-service for {} {}: {}", 
                method, path, e.getMessage());
            return null;
        }
    }

    /**
     * 获取用户的所有权限代码
     */
    private Collection<String> getUserPermissions(Authentication authentication) {
        Set<String> permissions = new HashSet<>();
        
        // 从GrantedAuthority中提取权限
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String auth = authority.getAuthority();
            
            // 处理ROLE_开头的角色
            if (auth.startsWith("ROLE_")) {
                String roleName = auth.substring(5); // 移除 "ROLE_" 前缀
                
                // 从 auth-service 远程查询该角色的所有权限
                if (permissionServiceClient != null) {
                    try {
                        String cacheKey = ROLE_PERMISSION_CACHE_PREFIX + roleName;
                        
                        // 先从缓存查询
                        Set<String> cachedPermissions = null;
                        if (redisTemplate != null) {
                            try {
                                Set<String> cached = redisTemplate.opsForSet().members(cacheKey);
                                if (cached != null && !cached.isEmpty()) {
                                    cachedPermissions = cached;
                                    logger.debug("Cache hit for role {} permissions", roleName);
                                }
                            } catch (Exception e) {
                                logger.debug("Cache read failed: {}", e.getMessage());
                            }
                        }

                        if (cachedPermissions != null) {
                            permissions.addAll(cachedPermissions);
                        } else {
                            // 缓存未命中，从 auth-service 查询
                            Map<String, Object> response = permissionServiceClient.getRolePermissions(roleName);
                            @SuppressWarnings("unchecked")
                            List<String> rolePermissions = (List<String>) response.get("permissions");
                            
                            if (rolePermissions != null) {
                                permissions.addAll(rolePermissions);
                                
                                // 缓存角色权限
                                if (redisTemplate != null) {
                                    try {
                                        redisTemplate.opsForSet().add(cacheKey, 
                                            rolePermissions.toArray(new String[0]));
                                        redisTemplate.expire(cacheKey, CACHE_DURATION, TimeUnit.SECONDS);
                                    } catch (Exception e) {
                                        logger.debug("Cache write failed: {}", e.getMessage());
                                    }
                                }
                            }
                            
                            logger.debug("User {} has role {} with permissions: {}", 
                                authentication.getName(), roleName, rolePermissions);
                        }
                    } catch (Exception e) {
                        logger.error("Error querying permissions for role {}: {}", roleName, e.getMessage());
                    }
                }
            }
        }
        
        logger.debug("User {} total permissions: {}", authentication.getName(), permissions);
        return permissions;
    }
}
