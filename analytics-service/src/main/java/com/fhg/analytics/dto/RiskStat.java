package com.fhg.analytics.dto;

public record RiskStat(
        String riskLevel,
        String riskLabel,
        long count
) {
}
