package com.fhg.analytics.dto;

import java.time.OffsetDateTime;

public record TrendPoint(
        String requestId,
        String patientId,
        String riskLevel,
        int riskScore,
        Double confidence,
        String predictedLabel,
        String predictedClass,
        String finalClass,
        String finalLabel,
        String finalRiskLevel,
        String modelVersion,
        OffsetDateTime createdAt
) {
}
