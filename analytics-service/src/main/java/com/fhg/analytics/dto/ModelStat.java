package com.fhg.analytics.dto;

public record ModelStat(
        String modelVersion,
        long count,
        double avgConfidence,
        long highCount
) {
}
