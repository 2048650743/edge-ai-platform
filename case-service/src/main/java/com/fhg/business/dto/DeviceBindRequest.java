package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;

public record DeviceBindRequest(
        @NotBlank String deviceId,
        @NotBlank String patientId,
        String alias
) {
}

