package com.fhg.auth.service.impl;

import com.fhg.auth.mapper.ApiPermissionMapping;
import com.fhg.auth.mapper.ApiPermissionRepository;
import com.fhg.auth.service.PermissionQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

@Service
public class PermissionQueryServiceImpl implements PermissionQueryService {
    private static final Logger logger = LoggerFactory.getLogger(PermissionQueryServiceImpl.class);

    private final ApiPermissionRepository apiPermissionRepository;

    public PermissionQueryServiceImpl(ApiPermissionRepository apiPermissionRepository) {
        this.apiPermissionRepository = apiPermissionRepository;
    }

    @Override
    public String getPermissionForApi(String apiPath, String httpMethod) {
        if (apiPath == null || httpMethod == null) {
            logger.warn("apiPath or httpMethod is null");
            return null;
        }

        try {
            String permission = apiPermissionRepository.findPermissionByPathAndMethod(apiPath, httpMethod);
            
            if (permission != null) {
                logger.debug("Exact match for {} {} -> {}", httpMethod, apiPath, permission);
                return permission;
            }
            
            permission = matchByPattern(apiPath, httpMethod);
            
            logger.debug("API {} {} requires permission: {}", httpMethod, apiPath, permission);
            return permission;
        } catch (Exception e) {
            logger.error("Error querying permission for {} {}: {}", httpMethod, apiPath, e.getMessage());
            return null;
        }
    }

    private String matchByPattern(String apiPath, String httpMethod) {
        List<ApiPermissionMapping> allMappings = apiPermissionRepository.findAllApiPermissions();
        
        for (ApiPermissionMapping mapping : allMappings) {
            if (!httpMethod.equalsIgnoreCase(mapping.getHttpMethod())) {
                continue;
            }
            
            String pattern = mapping.getApiPath();
            if (matchPath(pattern, apiPath)) {
                logger.debug("Pattern match: {} matches {} -> {}", apiPath, pattern, mapping.getPermCode());
                return mapping.getPermCode();
            }
        }
        
        return null;
    }

    private boolean matchPath(String pattern, String path) {
        if (pattern.equals(path)) {
            return true;
        }
        
        if (!pattern.contains("{")) {
            return false;
        }
        
        String regex = pattern.replaceAll("\\{[^}]+\\}", "[^/]+");
        regex = "^" + regex + "$";
        
        return Pattern.matches(regex, path);
    }

    @Override
    public List<String> getPermissionsByRole(String roleKey) {
        if (roleKey == null) {
            logger.warn("roleKey is null");
            return new ArrayList<>();
        }

        try {
            Collection<String> permissions = apiPermissionRepository.findPermissionsByRole(roleKey);
            logger.debug("Role {} has permissions: {}", roleKey, permissions);
            return new ArrayList<>(permissions);
        } catch (Exception e) {
            logger.error("Error querying permissions for role {}: {}", roleKey, e.getMessage());
            return new ArrayList<>();
        }
    }
}
