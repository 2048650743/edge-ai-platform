package com.fhg.business.dto;

public record RiskStat(
        String riskLevel,
        String riskLabel,
        long count
) {
}
