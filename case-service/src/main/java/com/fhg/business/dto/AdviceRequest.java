package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.io.Serializable;

/**
 * 医生建议下发请求 DTO
 */
public record AdviceRequest(
        @NotBlank String patientId,
        String caseId,
        @NotNull AdviceType type,
        @NotBlank String content,
        @NotNull Priority priority,
        String validUntil
) implements Serializable {
    
    public enum AdviceType {
        RETEST,         // 复测
        CONSULTATION,   // 就诊
        MEDICATION,     // 药物咨询
        LIFESTYLE       // 生活方式
    }
    
    public enum Priority {
        LOW,      // 低
        MEDIUM,   // 中
        HIGH      // 高
    }
}