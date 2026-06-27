package com.fhg.business.dto;

import java.util.List;

public record SignalResponse(
        String requestId,
        Integer samplingRate,
        List<String> leadNames,
        List<Double> signal
) {
}
