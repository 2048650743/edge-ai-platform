package com.fhg.analytics.dto;

import java.util.List;

/**
 * 用户信息响应DTO
 * 从 auth-service 接收的用户信息
 */
public record UserInfoResponse(
        Long id,
        String username,
        String realName,
        String avatarUrl,
        String tenantId,
        List<String> roles
) {
}
