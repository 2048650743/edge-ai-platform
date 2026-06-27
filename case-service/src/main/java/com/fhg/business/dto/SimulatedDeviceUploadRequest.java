package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;

import java.util.List;
import java.util.Map;

public record SimulatedDeviceUploadRequest(
        @NotBlank String patientId,
        @Positive int samplingRate,
        List<String> leadNames,
        @NotEmpty List<List<Double>> signal,
        Map<String, String> metadata
) {
}

