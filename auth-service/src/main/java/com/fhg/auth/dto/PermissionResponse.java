package com.fhg.auth.dto;

public record PermissionResponse(
        Long id,
        String code,
        String name,
        String description
) {
}
