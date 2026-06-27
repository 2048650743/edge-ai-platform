package com.fhg.business.dto;

import java.time.OffsetDateTime;

public record CaseResultResponse(
        String requestId,
        String patientId,
        String patientName,
        String deviceId,
        String sourceType,
        String createdBy,
        String status,
        String predictedClass,
        String predictedLabel,
        Double confidence,
        Boolean rejected,
        String riskLevel,
        String finalClass,
        String finalLabel,
        String finalRiskLevel,
        String doctorComment,
        Integer latencyMs,
        String modelVersion,
        String errorMessage,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
