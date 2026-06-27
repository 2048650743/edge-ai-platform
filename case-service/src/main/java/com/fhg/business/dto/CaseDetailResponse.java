package com.fhg.business.dto;

import java.time.OffsetDateTime;

public record CaseDetailResponse(
        String requestId,
        String patientId,
        String deviceId,
        String sourceType,
        String createdBy,
        String status,
        String predictedClass,
        String predictedLabel,
        Double confidence,
        Boolean rejected,
        String riskLevel,
        Integer latencyMs,
        String modelVersion,
        String errorMessage,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        DiagnosisRecordDTO latestDiagnosis
) {
}
