package com.fhg.auth.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class JwtUtils {
    private final SecretKey secretKey;
    private final long expirationMs;

    public JwtUtils(
            // 密钥无源码默认值：未注入 JWT_SECRET 时启动直接失败（fail-fast），防止已知默认密钥被伪造 token
            @Value("${app.security.jwt.secret}") String secretKeyStr,
            @Value("${app.security.jwt.expiration-ms:86400000}") long expirationMs
    ) {
        this.secretKey = Keys.hmacShaKeyFor(secretKeyStr.getBytes());
        this.expirationMs = expirationMs;
    }

    public String generateToken(String username, String role, String realName, String avatarUrl, String tenantId) {
        return generateToken(username, role, realName, avatarUrl, tenantId, List.of(role), List.of(), null);
    }

    public String generateToken(
            String username,
            String role,
            String realName,
            String avatarUrl,
            String tenantId,
            List<String> roles,
            List<String> permissions
    ) {
        return generateToken(username, role, realName, avatarUrl, tenantId, roles, permissions, null);
    }

    public String generateToken(
            String username,
            String role,
            String realName,
            String avatarUrl,
            String tenantId,
            List<String> roles,
            List<String> permissions,
            String patientId
    ) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", role);
        claims.put("roles", roles);
        claims.put("permissions", permissions);
        claims.put("realName", realName);
        claims.put("avatarUrl", avatarUrl);
        claims.put("tenantId", tenantId);
        if (patientId != null && !patientId.isBlank()) {
            claims.put("patientId", patientId);
        }

        return Jwts.builder()
                .claims(claims)
                .subject(username)
                .issuedAt(new Date(System.currentTimeMillis()))
                .expiration(new Date(System.currentTimeMillis() + expirationMs))
                .signWith(secretKey)
                .compact();
    }

    public Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public String extractUsername(String token) {
        return extractAllClaims(token).getSubject();
    }

    public boolean isTokenValid(String token) {
        try {
            return extractAllClaims(token).getExpiration().after(new Date());
        } catch (Exception e) {
            return false;
        }
    }

    public String extractTenantId(String token) {
        Object value = extractAllClaims(token).get("tenantId");
        return value == null ? null : value.toString();
    }

    public String extractPatientId(String token) {
        Object value = extractAllClaims(token).get("patientId");
        return value == null ? null : value.toString();
    }

    public long getExpirationMs() {
        return expirationMs;
    }
}
