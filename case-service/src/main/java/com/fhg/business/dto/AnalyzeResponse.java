package com.fhg.business.dto;

import java.time.OffsetDateTime;

public record AnalyzeResponse(
        String requestId,
        String predictedClass,
        String predictedLabel,
        Double confidence,
        Boolean rejected,
        String riskLevel,
        Integer latencyMs,
        String modelVersion,
        OffsetDateTime timestamp
) {
}
