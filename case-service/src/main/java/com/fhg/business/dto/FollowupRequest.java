package com.fhg.business.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.io.Serializable;

/**
 * 随访计划请求 DTO
 */
public record FollowupRequest(
        @NotBlank String patientId,
        @NotBlank String title,
        String description,
        @NotNull String scheduledAt,
        String requestId
) implements Serializable {
}