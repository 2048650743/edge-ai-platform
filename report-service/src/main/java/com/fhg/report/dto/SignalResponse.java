package com.fhg.report.dto;

import java.util.List;

public record SignalResponse(
        String requestId,
        int samplingRate,
        List<String> leadNames,
        List<Double> signal
) {
}
