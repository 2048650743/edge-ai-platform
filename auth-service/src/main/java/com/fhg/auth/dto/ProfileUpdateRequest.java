package com.fhg.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record ProfileUpdateRequest(
        @NotBlank(message = "姓名不能为空")
        String realName,
        String avatarUrl,
        String gender,
        Integer age,
        String phone,
        String medicalHistory
) {
}
