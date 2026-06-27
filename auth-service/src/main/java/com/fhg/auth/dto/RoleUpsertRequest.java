package com.fhg.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record RoleUpsertRequest(
        @NotBlank(message = "角色标识不能为空")
        String roleKey,
        @NotBlank(message = "角色名称不能为空")
        String roleName,
        String description,
        Boolean enabled,
        @NotEmpty(message = "至少选择一个权限")
        List<String> permissionCodes
) {
}
