package com.fhg.analytics.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
public class DynamicPermissionInterceptor implements HandlerInterceptor {
    
    private final DynamicPermissionService dynamicPermissionService;
    private final ObjectMapper objectMapper;
    
    public DynamicPermissionInterceptor(DynamicPermissionService dynamicPermissionService) {
        this.dynamicPermissionService = dynamicPermissionService;
        this.objectMapper = new ObjectMapper();
    }
    
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String apiPath = extractApiPath(request.getRequestURI());
        String httpMethod = request.getMethod();
        
        log.debug("Checking permission for {} {}", httpMethod, apiPath);
        
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            log.warn("Unauthenticated request for {} {}", httpMethod, apiPath);
            sendForbiddenResponse(response, "User not authenticated");
            return false;
        }
        
        if (!dynamicPermissionService.hasPermission(apiPath, httpMethod, authentication)) {
            log.warn("Permission denied for user '{}' to access {} {}", 
                authentication.getName(), httpMethod, apiPath);
            sendForbiddenResponse(response, "Permission denied");
            return false;
        }
        
        return true;
    }
    
    private String extractApiPath(String requestUri) {
        // 移除上下文路径和查询参数
        String path = requestUri.split("\\?")[0];
        // 保留 /api 开始的部分
        int apiIndex = path.indexOf("/api");
        return apiIndex >= 0 ? path.substring(apiIndex) : path;
    }
    
    private void sendForbiddenResponse(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        
        Map<String, Object> result = new HashMap<>();
        result.put("code", 403);
        result.put("message", message);
        result.put("data", null);
        
        response.getWriter().write(objectMapper.writeValueAsString(result));
    }
}
