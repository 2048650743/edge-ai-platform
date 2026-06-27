package com.fhg.auth.service;

import com.fhg.auth.dto.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

public interface RbacService {
    List<String> getRoleKeysByUserId(Long userId);

    List<String> getPermissionCodesByUserId(Long userId);

    List<PermissionResponse> listPermissions();

    List<RoleResponse> listRoles(String operatorUsername);

    RoleResponse createRole(String operatorUsername, RoleUpsertRequest request);

    RoleResponse updateRole(String operatorUsername, Long roleId, RoleUpsertRequest request);

    List<UserResponse> listUsers(String operatorUsername);

    UserResponse createUser(String operatorUsername, UserCreateRequest request);

    UserResponse assignRoles(String operatorUsername, Long userId, UserRoleAssignRequest request);

    List<TenantResponse> listTenants(String operatorUsername);

    TenantResponse createTenant(String operatorUsername, TenantCreateRequest request);

    List<TenantResponse> listPublicTenants();

    UserResponse register(RegisterRequest request);

    ProfileResponse getProfile(String username);

    ProfileResponse updateProfile(String username, ProfileUpdateRequest request);

    ProfileResponse uploadAvatar(String username, MultipartFile file);

    void updatePassword(String username, PasswordUpdateRequest request);

    void revokeAllTokensByUsername(String username, StringRedisTemplate redisTemplate);

    String normalizedAvatarUrl(String avatarUrl);

    /**
     * 按姓名解析患者：查找到返回，未找到自动创建
     * 返回: { patientId, username, realName, isNew }
     */
    Map<String, Object> resolvePatient(String realName);
}
