package com.fhg.auth.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fhg.auth.dto.LoginRequest;
import com.fhg.auth.dto.LoginResponse;
import com.fhg.auth.dto.UpdateProfileRequest;
import com.fhg.auth.entity.SysUserEntity;
import com.fhg.auth.mapper.SysUserMapper;
import com.fhg.auth.security.JwtUtils;
import com.fhg.auth.service.RbacService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import jakarta.validation.Valid;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final Logger logger = LoggerFactory.getLogger(AuthController.class);
    private static final String TOKEN_PREFIX = "auth:token:";
    private static final String REFRESH_TOKEN_PREFIX = "auth:refresh:";
    private static final String USER_TOKEN_SET_PREFIX = "auth:user-tokens:";
    /** 登录失败计数：连续失败达到上限后锁定一段时间（防暴力破解） */
    private static final String LOGIN_FAIL_PREFIX = "auth:login-fail:";
    private static final int LOGIN_FAIL_MAX = 5;
    private static final Duration LOGIN_LOCK_DURATION = Duration.ofMinutes(15);
    /** user-token 集合的 TTL 取 refresh token 的最长寿命 */
    private static final Duration USER_TOKEN_SET_TTL = Duration.ofDays(7);

    private final AuthenticationManager authenticationManager;
    private final SysUserMapper sysUserMapper;
    private final JwtUtils jwtUtils;
    private final StringRedisTemplate redisTemplate;
    private final RbacService rbacService;

    public AuthController(
            AuthenticationManager authenticationManager,
            SysUserMapper sysUserMapper,
            JwtUtils jwtUtils,
            StringRedisTemplate redisTemplate,
            RbacService rbacService
    ) {
        this.authenticationManager = authenticationManager;
        this.sysUserMapper = sysUserMapper;
        this.jwtUtils = jwtUtils;
        this.redisTemplate = redisTemplate;
        this.rbacService = rbacService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        logger.info("Login request received for user: {}", request.username());

        // 防暴力破解：连续失败次数达到上限后按用户名锁定
        String failKey = LOGIN_FAIL_PREFIX + request.username();
        try {
            String failCount = redisTemplate.opsForValue().get(failKey);
            if (failCount != null && Integer.parseInt(failCount) >= LOGIN_FAIL_MAX) {
                Long ttl = redisTemplate.getExpire(failKey);
                long minutes = ttl == null || ttl < 0 ? LOGIN_LOCK_DURATION.toMinutes() : (ttl + 59) / 60;
                logger.warn("Login blocked - too many failures for user: {}", request.username());
                return ResponseEntity.status(429).body(Map.of(
                        "message", "失败次数过多，账号已临时锁定，请 " + Math.max(minutes, 1) + " 分钟后重试"));
            }
        } catch (NumberFormatException ignored) {
        }

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password())
            );
        } catch (org.springframework.security.authentication.BadCredentialsException e) {
            logger.warn("Login failed - bad credentials for user: {}", request.username());
            try {
                Long fails = redisTemplate.opsForValue().increment(failKey);
                if (fails != null && fails == 1) {
                    redisTemplate.expire(failKey, LOGIN_LOCK_DURATION);
                }
            } catch (Exception ex) {
                logger.warn("Login fail counter unavailable: {}", ex.getMessage());
            }
            return ResponseEntity.status(401).body(java.util.Map.of("message", "用户名或密码错误"));
        } catch (org.springframework.security.core.AuthenticationException e) {
            logger.warn("Login failed - authentication error for user: {}", request.username());
            return ResponseEntity.status(401).body(java.util.Map.of("message", "认证失败，请稍后重试"));
        } catch (Exception e) {
            logger.error("Login error for user: {}, errorType={}", request.username(), e.getClass().getSimpleName(), e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "服务暂时不可用，请稍后重试"));
        }

        // 登录成功：清空失败计数
        try {
            redisTemplate.delete(failKey);
        } catch (Exception ignored) {
        }

        SysUserEntity user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUserEntity>().eq(SysUserEntity::getUsername, request.username())
        );

        java.util.List<String> roles = rbacService.getRoleKeysByUserId(user.getId());
        if (roles.isEmpty()) {
            roles = java.util.List.of(user.getRole());
        }
        java.util.List<String> permissions = rbacService.getPermissionCodesByUserId(user.getId());
        String primaryRole = roles.contains("ADMIN") ? "ADMIN" : roles.get(0);
        String avatarUrl = rbacService.normalizedAvatarUrl(user.getAvatarUrl());

        String jwtToken = jwtUtils.generateToken(
                user.getUsername(),
                primaryRole,
                user.getRealName(),
                avatarUrl,
                user.getTenantId(),
                roles,
                permissions,
                user.getPatientId()
        );

        String refreshToken = UUID.randomUUID().toString();

        redisTemplate.opsForValue().set(
                TOKEN_PREFIX + jwtToken,
                user.getUsername(),
                Duration.ofMillis(jwtUtils.getExpirationMs())
        );
        redisTemplate.opsForValue().set(
                REFRESH_TOKEN_PREFIX + refreshToken,
                user.getUsername(),
                Duration.ofDays(7)
        );
        // 登记到用户 token 集合：revokeAllTokensByUsername（改密/封禁）依赖此集合撤销全部会话
        trackUserToken(user.getUsername(), jwtToken, refreshToken);

        return ResponseEntity.ok(new LoginResponse(
                jwtToken,
                refreshToken,
                user.getUsername(),
                user.getRealName(),
                primaryRole,
                avatarUrl,
                user.getTenantId(),
                roles,
                permissions,
                user.getPatientId(),
                user.getGender(),
                user.getAge(),
                user.getPhone(),
                user.getMedicalHistory()
        ));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody com.fhg.auth.dto.RefreshTokenRequest request) {
        String refreshToken = request.refreshToken();
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.status(401).body(Map.of("message", "刷新令牌不能为空"));
        }

        String username = redisTemplate.opsForValue().get(REFRESH_TOKEN_PREFIX + refreshToken);
        if (username == null) {
            return ResponseEntity.status(401).body(Map.of("message", "刷新令牌无效或已过期"));
        }

        SysUserEntity user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUserEntity>().eq(SysUserEntity::getUsername, username)
        );
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "用户不存在"));
        }

        java.util.List<String> roles = rbacService.getRoleKeysByUserId(user.getId());
        if (roles.isEmpty()) {
            roles = java.util.List.of(user.getRole());
        }
        java.util.List<String> permissions = rbacService.getPermissionCodesByUserId(user.getId());
        String primaryRole = roles.contains("ADMIN") ? "ADMIN" : roles.get(0);
        String avatarUrl = rbacService.normalizedAvatarUrl(user.getAvatarUrl());

        String jwtToken = jwtUtils.generateToken(
                user.getUsername(),
                primaryRole,
                user.getRealName(),
                avatarUrl,
                user.getTenantId(),
                roles,
                permissions,
                user.getPatientId()
        );

        String newRefreshToken = UUID.randomUUID().toString();
        redisTemplate.delete(REFRESH_TOKEN_PREFIX + refreshToken);
        redisTemplate.opsForValue().set(
                REFRESH_TOKEN_PREFIX + newRefreshToken,
                user.getUsername(),
                Duration.ofDays(7)
        );
        redisTemplate.opsForValue().set(
                TOKEN_PREFIX + jwtToken,
                user.getUsername(),
                Duration.ofMillis(jwtUtils.getExpirationMs())
        );
        // 刷新后同样登记，保证撤销集合覆盖当前会话
        trackUserToken(user.getUsername(), jwtToken, newRefreshToken);

        return ResponseEntity.ok(new LoginResponse(
                jwtToken,
                newRefreshToken,
                user.getUsername(),
                user.getRealName(),
                primaryRole,
                avatarUrl,
                user.getTenantId(),
                roles,
                permissions,
                user.getPatientId(),
                user.getGender(),
                user.getAge(),
                user.getPhone(),
                user.getMedicalHistory()
        ));
    }

    /**
     * 根据用户ID查询用户信息 (供其他微服务调用)
     * 微服务专用接口 - 跳过JWT验证
     */
    @GetMapping("/users/id/{userId}")
    public ResponseEntity<?> getUserById(@PathVariable Long userId) {
        try {
            SysUserEntity user = sysUserMapper.selectById(userId);
            if (user == null) {
                return ResponseEntity.status(404).body(java.util.Map.of("message", "用户不存在"));
            }
            java.util.List<String> roles = rbacService.getRoleKeysByUserId(userId);
            if (roles.isEmpty()) {
                roles = java.util.List.of(user.getRole());
            }
            return ResponseEntity.ok(new com.fhg.auth.dto.UserResponse(
                    user.getId(),
                    user.getUsername(),
                    user.getRealName(),
                    rbacService.normalizedAvatarUrl(user.getAvatarUrl()),
                    user.getTenantId(),
                    roles,
                    user.getPatientId(),
                    user.getGender(),
                    user.getAge(),
                    user.getPhone(),
                    user.getMedicalHistory()
            ));
        } catch (Exception e) {
            logger.error("Error querying user by id: {}", userId, e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "查询失败: " + e.getMessage()));
        }
    }

    /**
     * 根据用户名查询用户信息 (供其他微服务调用)
     * 微服务专用接口 - 跳过JWT验证
     */
    @GetMapping("/users/username/{username}")
    public ResponseEntity<?> getUserByUsername(@PathVariable String username) {
        try {
            SysUserEntity user = sysUserMapper.selectOne(
                    new LambdaQueryWrapper<SysUserEntity>().eq(SysUserEntity::getUsername, username)
            );
            if (user == null) {
                return ResponseEntity.status(404).body(java.util.Map.of("message", "用户不存在"));
            }
            java.util.List<String> roles = rbacService.getRoleKeysByUserId(user.getId());
            if (roles.isEmpty()) {
                roles = java.util.List.of(user.getRole());
            }
            return ResponseEntity.ok(new com.fhg.auth.dto.UserResponse(
                    user.getId(),
                    user.getUsername(),
                    user.getRealName(),
                    rbacService.normalizedAvatarUrl(user.getAvatarUrl()),
                    user.getTenantId(),
                    roles,
                    user.getPatientId(),
                    user.getGender(),
                    user.getAge(),
                    user.getPhone(),
                    user.getMedicalHistory()
            ));
        } catch (Exception e) {
            logger.error("Error querying user by username: {}", username, e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "查询失败: " + e.getMessage()));
        }
    }

    /**
     * 按 patientId 查询用户信息 (供其他微服务调用)
     * 微服务专用接口 - 跳过JWT验证
     */
    @GetMapping("/users/patient/{patientId}")
    public ResponseEntity<?> getUserByPatientId(@PathVariable String patientId) {
        try {
            LambdaQueryWrapper<SysUserEntity> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(SysUserEntity::getPatientId, patientId);
            SysUserEntity user = sysUserMapper.selectOne(wrapper);
            if (user == null) {
                return ResponseEntity.status(404).body(java.util.Map.of("message", "用户不存在"));
            }
            java.util.List<String> roles = rbacService.getRoleKeysByUserId(user.getId());
            if (roles.isEmpty()) {
                roles = java.util.List.of(user.getRole());
            }
            return ResponseEntity.ok(new com.fhg.auth.dto.UserResponse(
                    user.getId(),
                    user.getUsername(),
                    user.getRealName(),
                    rbacService.normalizedAvatarUrl(user.getAvatarUrl()),
                    user.getTenantId(),
                    roles,
                    user.getPatientId(),
                    user.getGender(),
                    user.getAge(),
                    user.getPhone(),
                    user.getMedicalHistory()
            ));
        } catch (Exception e) {
            logger.error("Error querying user by patientId: {}", patientId, e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "查询失败: " + e.getMessage()));
        }
    }

    /**
     * 检查用户是否存在 (供其他微服务调用)
     * 微服务专用接口 - 跳过JWT验证
     */
    @GetMapping("/users/exists/{userId}")
    public ResponseEntity<?> userExists(@PathVariable Long userId) {
        try {
            SysUserEntity user = sysUserMapper.selectById(userId);
            return ResponseEntity.ok(java.util.Map.of("exists", user != null));
        } catch (Exception e) {
            logger.error("Error checking user existence: {}", userId, e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "检查失败: " + e.getMessage()));
        }
    }

    /**
     * 退出登录 - 删除Redis中的token
     */
    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestHeader(value = "Authorization", required = false) String authHeader) {
        try {
            if (authHeader != null && authHeader.startsWith("Bearer ")) {
                String token = authHeader.substring(7);
                redisTemplate.delete(TOKEN_PREFIX + token);
                // 同步从撤销集合中移除，保持集合只包含仍有效的会话
                String username = jwtUtils.extractUsername(token);
                if (username != null) {
                    redisTemplate.opsForSet().remove(USER_TOKEN_SET_PREFIX + username, TOKEN_PREFIX + token);
                }
                logger.info("User logged out, token removed from Redis");
            }
            return ResponseEntity.ok(java.util.Map.of("message", "退出登录成功"));
        } catch (Exception e) {
            logger.error("Logout error: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "退出登录失败: " + e.getMessage()));
        }
    }

    /** 记录用户的 access/refresh token key，供 revokeAllTokensByUsername 全量撤销 */
    private void trackUserToken(String username, String jwtToken, String refreshToken) {
        try {
            String userTokenSetKey = USER_TOKEN_SET_PREFIX + username;
            redisTemplate.opsForSet().add(userTokenSetKey, TOKEN_PREFIX + jwtToken, REFRESH_TOKEN_PREFIX + refreshToken);
            redisTemplate.expire(userTokenSetKey, USER_TOKEN_SET_TTL);
        } catch (Exception e) {
            logger.warn("Failed to track user tokens for {}: {}", username, e.getMessage());
        }
    }

    /**
     * 修改用户信息 - 供移动端使用
     */
    @PutMapping("/profile")
    public ResponseEntity<?> updateProfile(
            @RequestBody UpdateProfileRequest request,
            @RequestHeader("Authorization") String authHeader) {
        try {
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                return ResponseEntity.status(401).body(java.util.Map.of("message", "未授权"));
            }
            
            String token = authHeader.substring(7);
            String username = jwtUtils.extractUsername(token);
            
            if (username == null) {
                return ResponseEntity.status(401).body(java.util.Map.of("message", "无效的token"));
            }
            
            SysUserEntity user = sysUserMapper.selectOne(
                    new LambdaQueryWrapper<SysUserEntity>().eq(SysUserEntity::getUsername, username)
            );
            
            if (user == null) {
                return ResponseEntity.status(404).body(java.util.Map.of("message", "用户不存在"));
            }
            
            if (request.realName() != null && !request.realName().isBlank()) {
                user.setRealName(request.realName().trim());
            }
            
            if (request.avatarUrl() != null && !request.avatarUrl().isBlank()) {
                user.setAvatarUrl(request.avatarUrl().trim());
            }
            
            if (request.gender() != null) user.setGender(request.gender());
            if (request.age() != null) user.setAge(request.age());
            if (request.phone() != null) user.setPhone(request.phone());
            if (request.medicalHistory() != null) user.setMedicalHistory(request.medicalHistory());
            
            sysUserMapper.updateById(user);
            
            java.util.List<String> roles = rbacService.getRoleKeysByUserId(user.getId());
            if (roles.isEmpty()) {
                roles = java.util.List.of(user.getRole());
            }
            
            return ResponseEntity.ok(new com.fhg.auth.dto.UserResponse(
                    user.getId(),
                    user.getUsername(),
                    user.getRealName(),
                    rbacService.normalizedAvatarUrl(user.getAvatarUrl()),
                    user.getTenantId(),
                    roles,
                    user.getPatientId(),
                    user.getGender(),
                    user.getAge(),
                    user.getPhone(),
                    user.getMedicalHistory()
            ));
        } catch (Exception e) {
            logger.error("Update profile error: {}", e.getMessage(), e);
            return ResponseEntity.status(500).body(java.util.Map.of("message", "修改失败: " + e.getMessage()));
        }
    }
}
