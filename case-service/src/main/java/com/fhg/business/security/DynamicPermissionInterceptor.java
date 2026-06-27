package com.fhg.business.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 动态权限检查拦截器
 * 在请求处理前检查用户是否有权限访问该API
 */
@Component
public class DynamicPermissionInterceptor implements HandlerInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(DynamicPermissionInterceptor.class);

    @Autowired(required = false)
    private DynamicPermissionService permissionService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) 
            throws Exception {
        
        // 如果权限服务不可用，允许通过（fallback）
        if (permissionService == null) {
            logger.warn("DynamicPermissionService not available, allowing request");
            return true;
        }

        // 获取当前用户认证信息
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        // 检查权限
        if (!permissionService.hasPermission(request, authentication)) {
            logger.warn("Permission denied for {} {} by user {}", 
                request.getMethod(), request.getRequestURI(), 
                authentication != null ? authentication.getName() : "anonymous");
            
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Access Denied\",\"message\":\"您没有权限访问此资源\"}");
            return false;
        }

        return true;
    }
}
