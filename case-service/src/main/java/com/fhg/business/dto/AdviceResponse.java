package com.fhg.business.dto;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 医生建议响应 DTO
 */
public record AdviceResponse(
        String id,
        String patientId,
        String caseId,
        AdviceType type,
        String content,
        Priority priority,
        String validUntil,
        AdviceStatus status,
        LocalDateTime createdAt,
        LocalDateTime acknowledgedAt,
        LocalDateTime completedAt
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
    
    public enum AdviceStatus {
        PENDING,        // 待处理
        ACKNOWLEDGED,   // 已确认
        COMPLETED,      // 已完成
        EXPIRED         // 已过期
    }
}