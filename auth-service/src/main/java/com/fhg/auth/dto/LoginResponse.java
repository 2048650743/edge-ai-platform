package com.fhg.auth.dto;

import java.util.List;

public record LoginResponse(
        String token,
        String refreshToken,
        String username,
        String realName,
        String role,
        String avatarUrl,
        String tenantId,
        List<String> roles,
        List<String> permissions,
        String patientId,
        String gender,
        Integer age,
        String phone,
        String medicalHistory
) {}
