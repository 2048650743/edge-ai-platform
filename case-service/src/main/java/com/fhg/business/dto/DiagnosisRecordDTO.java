package com.fhg.business.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DiagnosisRecordDTO {
    private String requestId;
    private String patientId;
    private String diagnosisStage;      // 诊断阶段: AI, INITIAL, REVIEW
    
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime timestamp;
    
    private String riskLevel;
    private Double confidence;
    private String predictedClass;
    private String predictedLabel;
    private String finalClass;
    private String finalLabel;
    private String finalRiskLevel;
    private Boolean rejected;
    private String doctorComment;
    private String recommendedAction;
    private String doctorName;
}
