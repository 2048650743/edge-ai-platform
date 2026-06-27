package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

public record AnalyzeRequest(
        @NotBlank String requestId,
        @NotBlank String patientId,
        @Positive int samplingRate,
        List<String> leadNames,
        @NotEmpty List<List<Double>> signal,
        Map<String, String> metadata,
        String sourceType,
        String createdBy
) implements Serializable {
    
    public AnalyzeRequest(
            @NotBlank String requestId,
            @NotBlank String patientId,
            @Positive int samplingRate,
            List<String> leadNames,
            @NotEmpty List<List<Double>> signal,
            Map<String, String> metadata
    ) {
        this(requestId, patientId, samplingRate, leadNames, signal, metadata, null, null);
    }
    /**
     * Get lead names with fallback to generated defaults.
     * If leadNames is null or empty, generates default names like "ECG-0", "ECG-1", etc.
     */
    public List<String> getLeadNamesOrDefault() {
        if (leadNames != null && !leadNames.isEmpty()) {
            return leadNames;
        }
        // Generate default lead names based on signal channel count
        List<List<Double>> signalData = signal();
        int channelCount = signalData != null && !signalData.isEmpty() 
            ? signalData.get(0).size() 
            : 1;
        List<String> defaultNames = new java.util.ArrayList<>();
        for (int i = 0; i < channelCount; i++) {
            defaultNames.add("ECG-" + i);
        }
        return defaultNames;
    }
}
