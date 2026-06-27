package com.fhg.business.dto;

import java.time.OffsetDateTime;

public record DeviceBindingResponse(
        String deviceId,
        String patientId,
        String alias,
        String tenantId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}

