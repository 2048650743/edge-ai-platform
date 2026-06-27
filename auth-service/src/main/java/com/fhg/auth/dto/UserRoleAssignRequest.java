package com.fhg.auth.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record UserRoleAssignRequest(
        @NotEmpty(message = "至少选择一个角色")
        List<Long> roleIds
) {
}
