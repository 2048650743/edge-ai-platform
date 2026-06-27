package com.fhg.auth.dto;

import java.util.List;

public record UserResponse(
        Long id,
        String username,
        String realName,
        String avatarUrl,
        String tenantId,
        List<String> roles,
        String patientId,
        String gender,
        Integer age,
        String phone,
        String medicalHistory
) {
}
