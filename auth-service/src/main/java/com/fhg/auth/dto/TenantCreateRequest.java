package com.fhg.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record TenantCreateRequest(
        @NotBlank(message = "tenantId is required")
        String tenantId,
        @NotBlank(message = "tenantName is required")
        String tenantName
) {
}
