package com.fhg.auth.dto;

import java.util.List;

public record RoleResponse(
        Long id,
        String roleKey,
        String roleName,
        String description,
        Boolean enabled,
        List<String> permissionCodes
) {
}
