package com.fhg.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fhg.auth.dto.*;
import com.fhg.auth.entity.*;
import com.fhg.auth.mapper.*;
import com.fhg.auth.service.AvatarStorageService;
import com.fhg.auth.service.RbacService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RbacServiceImpl implements RbacService {
    private static final Logger LOGGER = LoggerFactory.getLogger(RbacServiceImpl.class);
    private static final String DEFAULT_TENANT = "DEFAULT";
    private static final String GLOBAL_TENANT = "GLOBAL";
    private static final Set<String> TENANT_ASSIGNABLE_ROLE_KEYS = Set.of("DOCTOR", "TENANT_ADMIN");

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysTenantMapper sysTenantMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final SysRolePermissionMapper sysRolePermissionMapper;
    private final PasswordEncoder passwordEncoder;
    private final AvatarStorageService avatarStorageService;
    private final String defaultAvatarUrl;

    public RbacServiceImpl(
            SysUserMapper sysUserMapper,
            SysRoleMapper sysRoleMapper,
            SysTenantMapper sysTenantMapper,
            SysPermissionMapper sysPermissionMapper,
            SysUserRoleMapper sysUserRoleMapper,
            SysRolePermissionMapper sysRolePermissionMapper,
            PasswordEncoder passwordEncoder,
            AvatarStorageService avatarStorageService,
            @Value("${app.avatar.default-url:/default-avatar.svg}") String defaultAvatarUrl
    ) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
        this.sysTenantMapper = sysTenantMapper;
        this.sysPermissionMapper = sysPermissionMapper;
        this.sysUserRoleMapper = sysUserRoleMapper;
        this.sysRolePermissionMapper = sysRolePermissionMapper;
        this.passwordEncoder = passwordEncoder;
        this.avatarStorageService = avatarStorageService;
        this.defaultAvatarUrl = defaultAvatarUrl;
    }

    @Override
    public List<String> getRoleKeysByUserId(Long userId) {
        return sysRoleMapper.findByUserId(userId).stream().map(SysRoleEntity::getRoleKey).toList();
    }

    @Override
    public List<String> getPermissionCodesByUserId(Long userId) {
        return sysPermissionMapper.findByUserId(userId).stream().map(SysPermissionEntity::getPermCode).toList();
    }

    @Override
    public List<PermissionResponse> listPermissions() {
        return sysPermissionMapper.selectList(new LambdaQueryWrapper<SysPermissionEntity>()
                        .orderByAsc(SysPermissionEntity::getId))
                .stream()
                .map(item -> new PermissionResponse(item.getId(), item.getPermCode(), item.getPermName(), item.getDescription()))
                .toList();
    }

    @Override
    public List<RoleResponse> listRoles(String operatorUsername) {
        AdminScope scope = requireAdminScope(operatorUsername);
        List<SysRoleEntity> roles = sysRoleMapper.selectList(new LambdaQueryWrapper<SysRoleEntity>()
                .eq(SysRoleEntity::getEnabled, true)
                .orderByAsc(SysRoleEntity::getId));
        if (!scope.platformAdmin()) {
            roles = roles.stream()
                    .filter(role -> TENANT_ASSIGNABLE_ROLE_KEYS.contains(role.getRoleKey()))
                    .toList();
        }
        
        // 批量加载所有角色的权限，避免N+1查询
        List<Long> roleIds = roles.stream().map(SysRoleEntity::getId).toList();
        Map<Long, List<String>> permsByRole = sysPermissionMapper.findByRoleIds(roleIds)
                .stream()
                .collect(Collectors.groupingBy(
                        p -> p.getRoleId(),
                        Collectors.mapping(SysPermissionEntity::getPermCode, Collectors.toList())
                ));
        
        return roles.stream().map(role -> new RoleResponse(
                role.getId(),
                role.getRoleKey(),
                role.getRoleName(),
                role.getDescription(),
                role.getEnabled(),
                permsByRole.getOrDefault(role.getId(), List.of())
        )).toList();
    }

    /**
     * 创建新角色（仅平台管理员）
     * 
     * 验证操作者权限、角色key唯一性、并绑定权限
     * 所有权限变更操作会记录审计日志
     * 
     * @param operatorUsername 操作者用户名（必须为平台管理员）
     * @param request 角色创建请求 (roleKey, roleName, description, enabled, permissionCodes)
     * @return 创建后的角色响应
     * @throws RuntimeException 操作者非平台管理员
     * @throws IllegalArgumentException 角色key已存在
     */
    @Transactional
    @Override
    public RoleResponse createRole(String operatorUsername, RoleUpsertRequest request) {
        requirePlatformAdmin(operatorUsername);
        SysRoleEntity exists = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRoleEntity>()
                .eq(SysRoleEntity::getRoleKey, request.roleKey()));
        if (exists != null) {
            LOGGER.warn("Attempted to create duplicate role key: {} by user: {}", request.roleKey(), operatorUsername);
            throw new IllegalArgumentException("role key already exists");
        }
        SysRoleEntity role = new SysRoleEntity();
        role.setRoleKey(request.roleKey().trim().toUpperCase(Locale.ROOT));
        role.setRoleName(request.roleName().trim());
        role.setDescription(request.description());
        role.setEnabled(request.enabled() == null || request.enabled());
        role.setUpdatedAt(LocalDateTime.now());
        sysRoleMapper.insert(role);
        replaceRolePermissions(role.getId(), request.permissionCodes());
        
        LOGGER.info("Role created: roleKey={}, roleName={}, operatorUsername={}, permissionCount={}",
                role.getRoleKey(), role.getRoleName(), operatorUsername,
                request.permissionCodes() != null ? request.permissionCodes().size() : 0);
        
        return buildRoleResponse(role.getId());
    }

    /**
     * 更新角色信息（仅平台管理员）
     * 
     * @param operatorUsername 操作者用户名（必须为平台管理员）
     * @param roleId 角色ID
     * @param request 角色更新请求 (roleName, description, enabled, permissionCodes)
     * @return 更新后的角色响应
     * @throws RuntimeException 操作者非平台管理员或角色不存在
     */
    @Transactional
    @Override
    public RoleResponse updateRole(String operatorUsername, Long roleId, RoleUpsertRequest request) {
        requirePlatformAdmin(operatorUsername);
        SysRoleEntity role = requireRole(roleId);
        role.setRoleName(request.roleName().trim());
        role.setDescription(request.description());
        role.setEnabled(request.enabled() == null || request.enabled());
        role.setUpdatedAt(LocalDateTime.now());
        sysRoleMapper.updateById(role);
        replaceRolePermissions(roleId, request.permissionCodes());
        
        LOGGER.info("Role updated: roleId={}, roleKey={}, operatorUsername={}, permissionCount={}",
                roleId, role.getRoleKey(), operatorUsername,
                request.permissionCodes() != null ? request.permissionCodes().size() : 0);
        
        return buildRoleResponse(roleId);
    }

    @Override
    public List<UserResponse> listUsers(String operatorUsername) {
        AdminScope scope = requireAdminScope(operatorUsername);
        LambdaQueryWrapper<SysUserEntity> queryWrapper = new LambdaQueryWrapper<SysUserEntity>()
                .orderByAsc(SysUserEntity::getId);
        if (!scope.platformAdmin()) {
            queryWrapper.eq(SysUserEntity::getTenantId, scope.user().getTenantId());
        }
        List<SysUserEntity> users = sysUserMapper.selectList(queryWrapper);
        
        // 批量加载所有用户的角色，避免N+1查询
        List<Long> userIds = users.stream().map(SysUserEntity::getId).toList();
        Map<Long, List<String>> rolesByUser = sysRoleMapper.findByUserIds(userIds)
                .stream()
                .collect(Collectors.groupingBy(
                        r -> r.getUserId(),
                        Collectors.mapping(SysRoleEntity::getRoleKey, Collectors.toList())
                ));
        
        return users.stream()
                .map(user -> new UserResponse(
                        user.getId(),
                        user.getUsername(),
                        user.getRealName(),
                        normalizedAvatarUrl(user.getAvatarUrl()),
                        user.getTenantId(),
                        rolesByUser.getOrDefault(user.getId(), List.of()),
                        user.getPatientId(),
                        user.getGender(),
                        user.getAge(),
                        user.getPhone(),
                        user.getMedicalHistory()
                ))
                .toList();
    }

    /**
     * 创建新用户（管理员操作，若非平台管理员则仅可创建同租户用户）
     * 
     * 验证操作权限、用户名唯一性、租户存在性、角色有效性
     * 分配指定角色并记录审计日志
     * 
     * @param operatorUsername 操作者用户名
     * @param request 用户创建请求 (username, realName, password, tenantId, roleIds, avatarUrl)
     * @return 创建后的用户响应
     * @throws RuntimeException 无操作权限或租户不存在
     * @throws IllegalArgumentException 用户名已存在
     */
    @Transactional
    @Override
    public UserResponse createUser(String operatorUsername, UserCreateRequest request) {
        AdminScope scope = requireAdminScope(operatorUsername);
        SysUserEntity exists = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUserEntity>()
                .eq(SysUserEntity::getUsername, request.username()));
        if (exists != null) {
            LOGGER.warn("Attempted to create duplicate username: {} by user: {}", request.username(), operatorUsername);
            throw new IllegalArgumentException("username already exists");
        }
        String tenantId = resolveManagedTenantId(scope, request.tenantId());
        requireTenantExists(tenantId, false);
        List<SysRoleEntity> roles = loadRolesByIds(scope, request.roleIds());
        SysUserEntity user = new SysUserEntity();
        user.setUsername(request.username().trim());
        user.setRealName(request.realName().trim());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setTenantId(tenantId);
        user.setAvatarUrl(request.avatarUrl());
        user.setRole(resolvePrimaryRole(roles));
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.insert(user);
        bindUserRoles(user.getId(), roles.stream().map(SysRoleEntity::getId).toList());
        
        LOGGER.info("User created: username={}, tenantId={}, roleCount={}, operatorUsername={}",
                user.getUsername(), user.getTenantId(), roles.size(), operatorUsername);
        
        return buildUserResponse(user.getId());
    }

    @Transactional
    @Override
    public UserResponse assignRoles(String operatorUsername, Long userId, UserRoleAssignRequest request) {
        AdminScope scope = requireAdminScope(operatorUsername);
        SysUserEntity user = requireUser(userId);
        validateManagedUser(scope, user);
        List<SysRoleEntity> roles = loadRolesByIds(scope, request.roleIds());
        bindUserRoles(userId, request.roleIds());
        user.setRole(resolvePrimaryRole(roles));
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.updateById(user);
        return buildUserResponse(userId);
    }

    @Override
    public List<TenantResponse> listTenants(String operatorUsername) {
        AdminScope scope = requireAdminScope(operatorUsername);
        LambdaQueryWrapper<SysTenantEntity> queryWrapper = new LambdaQueryWrapper<SysTenantEntity>()
                .orderByAsc(SysTenantEntity::getTenantId);
        if (!scope.platformAdmin()) {
            queryWrapper.eq(SysTenantEntity::getTenantId, scope.user().getTenantId());
        }
        return sysTenantMapper.selectList(queryWrapper).stream().map(this::mapTenant).toList();
    }

    @Transactional
    @Override
    public TenantResponse createTenant(String operatorUsername, TenantCreateRequest request) {
        requirePlatformAdmin(operatorUsername);
        String tenantId = normalizeTenantId(request.tenantId());
        if (GLOBAL_TENANT.equalsIgnoreCase(tenantId)) {
            throw new IllegalArgumentException("GLOBAL tenant is reserved");
        }
        SysTenantEntity exists = sysTenantMapper.selectById(tenantId);
        if (exists != null) {
            throw new IllegalArgumentException("tenant already exists");
        }
        SysTenantEntity tenant = new SysTenantEntity();
        tenant.setTenantId(tenantId);
        tenant.setTenantName(request.tenantName().trim());
        tenant.setEnabled(true);
        tenant.setUpdatedAt(LocalDateTime.now());
        sysTenantMapper.insert(tenant);
        return mapTenant(tenant);
    }

    @Override
    public List<TenantResponse> listPublicTenants() {
        return sysTenantMapper.findEnabled().stream()
                .filter(tenant -> !GLOBAL_TENANT.equalsIgnoreCase(tenant.getTenantId()))
                .map(this::mapTenant)
                .toList();
    }

    @Transactional
    @Override
    public UserResponse register(RegisterRequest request) {
        SysUserEntity exists = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUserEntity>()
                .eq(SysUserEntity::getUsername, request.username()));
        if (exists != null) {
            throw new IllegalArgumentException("username already exists");
        }
        String tenantId = normalizeTenantId(request.tenantId());
        requireTenantExists(tenantId, true);
        
        // 安全策略：公开注册一律为 PATIENT；只有已登录的管理员才能指定 DOCTOR 等角色
        String roleKey = "PATIENT";
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean adminCaller = authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                        .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (adminCaller && request.role() != null && !request.role().isBlank()) {
            roleKey = request.role().trim().toUpperCase(Locale.ROOT);
            if (!roleKey.equals("PATIENT") && !roleKey.equals("DOCTOR")) {
                roleKey = "PATIENT";
            }
        }
        
        SysRoleEntity role = sysRoleMapper.selectOne(new LambdaQueryWrapper<SysRoleEntity>()
                .eq(SysRoleEntity::getRoleKey, roleKey)
                .eq(SysRoleEntity::getEnabled, true));
        if (role == null) {
            throw new IllegalStateException("default " + roleKey + " role is missing");
        }
        SysUserEntity user = new SysUserEntity();
        user.setUsername(request.username().trim());
        user.setRealName(request.realName().trim());
        user.setPassword(passwordEncoder.encode(request.password()));
        user.setTenantId(tenantId);
        user.setAvatarUrl(request.avatarUrl());
        user.setRole(roleKey);
        user.setUpdatedAt(LocalDateTime.now());
        
        if ("PATIENT".equals(roleKey)) {
            String patientId = generatePatientId(tenantId);
            user.setPatientId(patientId);
        }
        
        sysUserMapper.insert(user);
        bindUserRoles(user.getId(), List.of(role.getId()));
        return buildUserResponse(user.getId());
    }
    
    private String generatePatientId(String tenantId) {
        String tenantPrefix = tenantId.length() >= 4 ? tenantId.substring(0, 4).toUpperCase() : tenantId.toUpperCase();
        String timestamp = String.valueOf(System.currentTimeMillis());
        String random = String.format("%04d", java.util.concurrent.ThreadLocalRandom.current().nextInt(10000));
        return "P" + tenantPrefix + "-" + timestamp.substring(timestamp.length() - 8) + random;
    }

    /** 生成 6 位数字随机密码，方便医生口头告知患者 */
    private String generateRandomPassword() {
        return String.format("%06d", java.util.concurrent.ThreadLocalRandom.current().nextInt(100000, 999999));
    }

    @Override
    public Map<String, Object> resolvePatient(String realName) {
        String trimmed = realName.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalStateException("患者姓名不能为空");
        }

        // 搜索所有匹配 realName 且角色为 PATIENT 的用户
        List<SysUserEntity> candidates = sysUserMapper.selectList(
            new LambdaQueryWrapper<SysUserEntity>()
                .eq(SysUserEntity::getRealName, trimmed)
                .eq(SysUserEntity::getRole, "PATIENT")
        );

        if (candidates.size() == 1) {
            SysUserEntity user = candidates.get(0);
            return Map.of(
                "patientId", user.getPatientId() != null ? user.getPatientId() : user.getUsername(),
                "username", user.getUsername(),
                "realName", user.getRealName(),
                "isNew", false
            );
        }

        if (candidates.size() > 1) {
            // 多个同名患者，返回列表供前端选择
            List<Map<String, String>> list = candidates.stream().map(u -> Map.of(
                "patientId", u.getPatientId() != null ? u.getPatientId() : u.getUsername(),
                "username", u.getUsername(),
                "realName", u.getRealName() != null ? u.getRealName() : "",
                "tenantId", u.getTenantId() != null ? u.getTenantId() : ""
            )).toList();
            return Map.of("conflict", true, "candidates", list);
        }

        // 未找到，自动创建 — 用 patientId 作为登录账号（保证唯一）
        String tenantId = "GLOBAL";
        String patientId = generatePatientId(tenantId);
        String rawPassword = generateRandomPassword();

        SysUserEntity user = new SysUserEntity();
        user.setUsername(patientId);
        user.setRealName(trimmed);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setTenantId(tenantId);
        user.setRole("PATIENT");
        user.setPatientId(patientId);
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.insert(user);

        // 绑定 PATIENT 角色
        SysRoleEntity role = sysRoleMapper.selectOne(
            new LambdaQueryWrapper<SysRoleEntity>()
                .eq(SysRoleEntity::getRoleKey, "PATIENT")
                .eq(SysRoleEntity::getEnabled, true)
        );
        if (role != null) {
            bindUserRoles(user.getId(), List.of(role.getId()));
        }

        return Map.of(
            "patientId", patientId,
            "username", patientId,
            "realName", trimmed,
            "initialPassword", rawPassword,
            "isNew", true
        );
    }

    @Override
    public ProfileResponse getProfile(String username) {
        SysUserEntity user = requireUserByUsername(username);
        java.util.List<String> roles = getRoleKeysByUserId(user.getId());
        String primaryRole = roles.contains("ADMIN") ? "ADMIN" : (roles.isEmpty() ? user.getRole() : roles.get(0));
        return new ProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getRealName(),
                normalizedAvatarUrl(user.getAvatarUrl()),
                user.getTenantId(),
                user.getPatientId(),
                primaryRole,
                roles,
                getPermissionCodesByUserId(user.getId()),
                user.getGender(),
                user.getAge(),
                user.getPhone(),
                user.getMedicalHistory()
        );
    }

    @Transactional
    @Override
    public ProfileResponse updateProfile(String username, ProfileUpdateRequest request) {
        SysUserEntity user = requireUserByUsername(username);
        user.setRealName(request.realName().trim());
        user.setAvatarUrl(request.avatarUrl());
        if (request.gender() != null) user.setGender(request.gender());
        if (request.age() != null) user.setAge(request.age());
        if (request.phone() != null) user.setPhone(request.phone());
        if (request.medicalHistory() != null) user.setMedicalHistory(request.medicalHistory());
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.updateById(user);
        return getProfile(username);
    }

    @Transactional
    @Override
    public ProfileResponse uploadAvatar(String username, MultipartFile file) {
        SysUserEntity user = requireUserByUsername(username);
        String avatarUrl = avatarStorageService.saveAvatar(username, file);
        user.setAvatarUrl(avatarUrl);
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.updateById(user);
        return getProfile(username);
    }

    @Transactional
    @Override
    public void updatePassword(String username, PasswordUpdateRequest request) {
        SysUserEntity user = requireUserByUsername(username);
        if (!passwordEncoder.matches(request.oldPassword(), user.getPassword())) {
            throw new IllegalArgumentException("old password is incorrect");
        }
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.setUpdatedAt(LocalDateTime.now());
        sysUserMapper.updateById(user);
    }

    private RoleResponse buildRoleResponse(Long roleId) {
        SysRoleEntity role = requireRole(roleId);
        List<String> permissionCodes = sysPermissionMapper.findByRoleId(roleId).stream().map(SysPermissionEntity::getPermCode).toList();
        return new RoleResponse(role.getId(), role.getRoleKey(), role.getRoleName(), role.getDescription(), role.getEnabled(), permissionCodes);
    }

    private UserResponse buildUserResponse(Long userId) {
        SysUserEntity user = requireUser(userId);
        return new UserResponse(user.getId(), user.getUsername(), user.getRealName(), normalizedAvatarUrl(user.getAvatarUrl()), user.getTenantId(), getRoleKeysByUserId(user.getId()), user.getPatientId(), user.getGender(), user.getAge(), user.getPhone(), user.getMedicalHistory());
    }

    private TenantResponse mapTenant(SysTenantEntity tenant) {
        return new TenantResponse(tenant.getTenantId(), tenant.getTenantName(), tenant.getEnabled());
    }

    private SysRoleEntity requireRole(Long roleId) {
        SysRoleEntity role = sysRoleMapper.selectById(roleId);
        if (role == null) {
            throw new IllegalArgumentException("role does not exist");
        }
        return role;
    }

    private SysUserEntity requireUser(Long userId) {
        SysUserEntity user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("user does not exist");
        }
        return user;
    }

    private SysUserEntity requireUserByUsername(String username) {
        SysUserEntity user = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUserEntity>()
                .eq(SysUserEntity::getUsername, username));
        if (user == null) {
            throw new IllegalArgumentException("user does not exist");
        }
        return user;
    }

    private List<SysRoleEntity> loadRolesByIds(AdminScope scope, List<Long> roleIds) {
        List<Long> ids = roleIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("at least one role must be selected");
        }
        List<SysRoleEntity> roles = sysRoleMapper.selectBatchIds(ids);
        if (roles.size() != ids.size()) {
            throw new IllegalArgumentException("contains invalid roles");
        }
        if (!scope.platformAdmin()) {
            boolean invalid = roles.stream()
                    .map(SysRoleEntity::getRoleKey)
                    .anyMatch(roleKey -> !TENANT_ASSIGNABLE_ROLE_KEYS.contains(roleKey));
            if (invalid) {
                throw new IllegalArgumentException("tenant admins can only assign tenant-scoped roles");
            }
        }
        return roles;
    }

    private String resolvePrimaryRole(List<SysRoleEntity> roles) {
        Optional<SysRoleEntity> admin = roles.stream().filter(item -> "ADMIN".equals(item.getRoleKey())).findFirst();
        return admin.map(SysRoleEntity::getRoleKey).orElse(roles.get(0).getRoleKey());
    }

    private void replaceRolePermissions(Long roleId, List<String> permissionCodes) {
        List<String> normalizedCodes = permissionCodes.stream()
                .filter(Objects::nonNull)
                .map(code -> code.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        if (normalizedCodes.isEmpty()) {
            throw new IllegalArgumentException("at least one permission must be selected");
        }
        List<SysPermissionEntity> permissions = sysPermissionMapper.selectList(new LambdaQueryWrapper<SysPermissionEntity>()
                .in(SysPermissionEntity::getPermCode, normalizedCodes));
        if (permissions.size() != normalizedCodes.size()) {
            Set<String> exists = permissions.stream().map(SysPermissionEntity::getPermCode).collect(Collectors.toSet());
            String invalid = normalizedCodes.stream().filter(code -> !exists.contains(code)).collect(Collectors.joining(","));
            throw new IllegalArgumentException("contains invalid permissions: " + invalid);
        }
        sysRolePermissionMapper.delete(new LambdaQueryWrapper<SysRolePermissionEntity>()
                .eq(SysRolePermissionEntity::getRoleId, roleId));
        permissions.forEach(permission -> {
            SysRolePermissionEntity row = new SysRolePermissionEntity();
            row.setRoleId(roleId);
            row.setPermissionId(permission.getId());
            sysRolePermissionMapper.insert(row);
        });
    }

    private void bindUserRoles(Long userId, List<Long> roleIds) {
        sysUserRoleMapper.delete(new LambdaQueryWrapper<SysUserRoleEntity>()
                .eq(SysUserRoleEntity::getUserId, userId));
        roleIds.stream().distinct().forEach(roleId -> {
            SysUserRoleEntity relation = new SysUserRoleEntity();
            relation.setUserId(userId);
            relation.setRoleId(roleId);
            sysUserRoleMapper.insert(relation);
        });
    }

    @Transactional
    @Override
    public void revokeAllTokensByUsername(String username, org.springframework.data.redis.core.StringRedisTemplate redisTemplate) {
        // 使用专用 SET 追踪用户的所有 tokens，避免 KEYS 命令阻塞
        String userTokenSetKey = "auth:user-tokens:" + username;
        Set<String> tokenKeys = redisTemplate.opsForSet().members(userTokenSetKey);
        
        if (tokenKeys == null || tokenKeys.isEmpty()) {
            LOGGER.debug("No tokens found for user: {}", username);
            return;
        }
        
        int revokedCount = 0;
        for (String tokenKey : tokenKeys) {
            Boolean deleted = redisTemplate.delete(tokenKey);
            if (Boolean.TRUE.equals(deleted)) {
                revokedCount++;
            }
        }
        
        // 清空用户 tokens 集合
        redisTemplate.delete(userTokenSetKey);
        LOGGER.info("Revoked {} tokens for user: {}", revokedCount, username);
    }

    private AdminScope requireAdminScope(String operatorUsername) {
        SysUserEntity user = requireUserByUsername(operatorUsername);
        List<String> roles = getRoleKeysByUserId(user.getId());
        if (roles.isEmpty() && user.getRole() != null && !user.getRole().isBlank()) {
            roles = List.of(user.getRole());
        }
        return new AdminScope(user, roles, isPlatformAdmin(user, roles));
    }

    private void requirePlatformAdmin(String operatorUsername) {
        AdminScope scope = requireAdminScope(operatorUsername);
        if (!scope.platformAdmin()) {
            throw new IllegalArgumentException("platform admin access required");
        }
    }

    private boolean isPlatformAdmin(SysUserEntity user, List<String> roles) {
        return GLOBAL_TENANT.equalsIgnoreCase(user.getTenantId()) && roles.contains("ADMIN");
    }

    private String resolveManagedTenantId(AdminScope scope, String requestedTenantId) {
        if (scope.platformAdmin()) {
            return normalizeTenantId(requestedTenantId);
        }
        String currentTenantId = scope.user().getTenantId();
        if (requestedTenantId == null || requestedTenantId.isBlank()) {
            return currentTenantId;
        }
        String normalized = normalizeTenantId(requestedTenantId);
        if (!currentTenantId.equalsIgnoreCase(normalized)) {
            throw new IllegalArgumentException("tenant admin can only manage users in the current tenant");
        }
        return currentTenantId;
    }

    private void validateManagedUser(AdminScope scope, SysUserEntity user) {
        if (scope.platformAdmin()) {
            return;
        }
        if (!scope.user().getTenantId().equalsIgnoreCase(user.getTenantId())) {
            throw new IllegalArgumentException("tenant admin can only manage users in the current tenant");
        }
    }

    private void requireTenantExists(String tenantId, boolean disallowGlobal) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId is required");
        }
        if (disallowGlobal && GLOBAL_TENANT.equalsIgnoreCase(tenantId)) {
            throw new IllegalArgumentException("public registration cannot use the GLOBAL tenant");
        }
        SysTenantEntity tenant = sysTenantMapper.selectById(tenantId);
        if (tenant == null || Boolean.FALSE.equals(tenant.getEnabled())) {
            throw new IllegalArgumentException("tenant does not exist or is disabled");
        }
    }

    private String normalizeTenantId(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return DEFAULT_TENANT;
        }
        return tenantId.trim().toUpperCase(Locale.ROOT);
    }

    @Override
    public String normalizedAvatarUrl(String avatarUrl) {
        return avatarUrl == null || avatarUrl.isBlank() ? defaultAvatarUrl : avatarUrl;
    }

    private record AdminScope(SysUserEntity user, List<String> roles, boolean platformAdmin) {
    }
}
