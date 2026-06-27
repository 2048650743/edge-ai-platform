package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DiagnosisRequest {
    @NotBlank
    private String requestId;
    
    private String patientId;
    
    private String diagnosisStage;
    
    private String predictedClass;
    
    private String predictedLabel;
    
    private Double confidence;
    
    private String riskLevel;
    
    private Boolean rejected;
    
    private String doctorComment;
    
    private String recommendedAction;
    
    private String doctorName;
}
