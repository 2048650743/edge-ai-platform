package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.io.Serializable;

/**
 * 患者反馈请求 DTO
 */
public record FeedbackRequest(
        @NotBlank String adviceId,
        @NotNull FeedbackStatus status,
        String reason
) implements Serializable {
    
    public enum FeedbackStatus {
        READ,           // 已阅读
        EXECUTED,       // 已执行
        NOT_EXECUTED    // 未执行
    }
}