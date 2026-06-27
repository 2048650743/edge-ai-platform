package com.fhg.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UserCreateRequest(
        @NotBlank(message = "用户名不能为空")
        String username,
        @NotBlank(message = "姓名不能为空")
        String realName,
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, message = "密码至少6位")
        String password,
        String tenantId,
        String avatarUrl,
        @NotEmpty(message = "至少选择一个角色")
        List<Long> roleIds
) {
}
