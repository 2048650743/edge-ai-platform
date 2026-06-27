package com.fhg.auth.dto;

public record TenantResponse(
        String tenantId,
        String tenantName,
        Boolean enabled
) {
}
