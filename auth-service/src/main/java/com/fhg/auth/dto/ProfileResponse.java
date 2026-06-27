package com.fhg.auth.dto;

import java.util.List;

public record ProfileResponse(
        Long id,
        String username,
        String realName,
        String avatarUrl,
        String tenantId,
        String patientId,
        String primaryRole,
        List<String> roles,
        List<String> permissions,
        String gender,
        Integer age,
        String phone,
        String medicalHistory
) {
}
