package com.fhg.auth.controller;

import com.fhg.auth.dto.*;
import com.fhg.auth.service.AvatarStorageService;
import com.fhg.auth.service.RbacService;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;

@RestController
@RequestMapping("/api/auth")
public class AuthAdminController {
    private final RbacService rbacService;
    private final AvatarStorageService avatarStorageService;

    public AuthAdminController(RbacService rbacService, AvatarStorageService avatarStorageService) {
        this.rbacService = rbacService;
        this.avatarStorageService = avatarStorageService;
    }

    @GetMapping("/admin/permissions")
    @PreAuthorize("hasAuthority('AUTH_ROLE_READ')")
    public ResponseEntity<List<PermissionResponse>> listPermissions() {
        return ResponseEntity.ok(rbacService.listPermissions());
    }

    @GetMapping("/admin/roles")
    @PreAuthorize("hasAuthority('AUTH_ROLE_READ')")
    public ResponseEntity<List<RoleResponse>> listRoles(Authentication authentication) {
        return ResponseEntity.ok(rbacService.listRoles(authentication.getName()));
    }

    @PostMapping("/admin/roles")
    @PreAuthorize("hasAuthority('AUTH_ROLE_MANAGE')")
    public ResponseEntity<RoleResponse> createRole(
            Authentication authentication,
            @Valid @RequestBody RoleUpsertRequest request
    ) {
        return ResponseEntity.ok(rbacService.createRole(authentication.getName(), request));
    }

    @PutMapping("/admin/roles/{roleId}")
    @PreAuthorize("hasAuthority('AUTH_ROLE_MANAGE')")
    public ResponseEntity<RoleResponse> updateRole(
            Authentication authentication,
            @PathVariable Long roleId,
            @Valid @RequestBody RoleUpsertRequest request
    ) {
        return ResponseEntity.ok(rbacService.updateRole(authentication.getName(), roleId, request));
    }

    @GetMapping("/admin/users")
    @PreAuthorize("hasAuthority('AUTH_USER_READ')")
    public ResponseEntity<List<UserResponse>> listUsers(Authentication authentication) {
        return ResponseEntity.ok(rbacService.listUsers(authentication.getName()));
    }

    @PostMapping("/admin/users")
    @PreAuthorize("hasAuthority('AUTH_USER_MANAGE')")
    public ResponseEntity<UserResponse> createUser(
            Authentication authentication,
            @Valid @RequestBody UserCreateRequest request
    ) {
        return ResponseEntity.ok(rbacService.createUser(authentication.getName(), request));
    }

    @PutMapping("/admin/users/{userId}/roles")
    @PreAuthorize("hasAuthority('AUTH_USER_ASSIGN_ROLE')")
    public ResponseEntity<UserResponse> assignRoles(
            Authentication authentication,
            @PathVariable Long userId,
            @Valid @RequestBody UserRoleAssignRequest request
    ) {
        return ResponseEntity.ok(rbacService.assignRoles(authentication.getName(), userId, request));
    }

    @GetMapping("/admin/tenants")
    @PreAuthorize("hasAuthority('AUTH_USER_READ')")
    public ResponseEntity<List<TenantResponse>> listTenants(Authentication authentication) {
        return ResponseEntity.ok(rbacService.listTenants(authentication.getName()));
    }

    @PostMapping("/admin/tenants")
    @PreAuthorize("hasAuthority('AUTH_USER_MANAGE')")
    public ResponseEntity<TenantResponse> createTenant(
            Authentication authentication,
            @Valid @RequestBody TenantCreateRequest request
    ) {
        return ResponseEntity.ok(rbacService.createTenant(authentication.getName(), request));
    }

    @GetMapping("/public/tenants")
    public ResponseEntity<List<TenantResponse>> listPublicTenants() {
        return ResponseEntity.ok(rbacService.listPublicTenants());
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.ok(rbacService.register(request));
    }

    /**
     * 按姓名解析患者：查找到返回，未找到自动创建
     * 供医生工作台调用（需要医生/管理员身份；case-service 内部调用走内部令牌）
     */
    @PostMapping("/resolve-patient")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN') or hasRole('INTERNAL')")
    public ResponseEntity<?> resolvePatient(@RequestBody Map<String, String> body) {
        String realName = body.get("realName");
        try {
            return ResponseEntity.ok(rbacService.resolvePatient(realName));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<ProfileResponse> me(Authentication authentication) {
        return ResponseEntity.ok(rbacService.getProfile(authentication.getName()));
    }

    @PutMapping("/me/profile")
    @PreAuthorize("hasAuthority('PROFILE_EDIT')")
    public ResponseEntity<ProfileResponse> updateProfile(
            Authentication authentication,
            @Valid @RequestBody ProfileUpdateRequest request
    ) {
        return ResponseEntity.ok(rbacService.updateProfile(authentication.getName(), request));
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('PROFILE_EDIT')")
    public ResponseEntity<ProfileResponse> uploadAvatar(
            Authentication authentication,
            @RequestPart("file") MultipartFile file
    ) {
        return ResponseEntity.ok(rbacService.uploadAvatar(authentication.getName(), file));
    }

    @GetMapping("/avatars/{filename}")
    public ResponseEntity<Resource> getAvatar(@PathVariable String filename) {
        Resource resource = avatarStorageService.loadAvatarAsResource(filename);
        String contentType = "application/octet-stream";
        try {
            Path path = resource.getFile().toPath();
            String detected = Files.probeContentType(path);
            if (StringUtils.hasText(detected)) {
                contentType = detected;
            }
        } catch (Exception ignored) {
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=86400")
                .contentType(MediaType.parseMediaType(contentType))
                .body(resource);
    }

    @PutMapping("/me/password")
    @PreAuthorize("hasAuthority('PROFILE_PASSWORD_CHANGE')")
    public ResponseEntity<Map<String, Object>> updatePassword(
            Authentication authentication,
            @Valid @RequestBody PasswordUpdateRequest request
    ) {
        rbacService.updatePassword(authentication.getName(), request);
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("code", 0);
        result.put("message", "password updated successfully");
        result.put("data", "");
        return ResponseEntity.ok(result);
    }

}
