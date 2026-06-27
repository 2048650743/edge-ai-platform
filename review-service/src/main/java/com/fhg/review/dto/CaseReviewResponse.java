package com.fhg.review.dto;

import java.time.OffsetDateTime;

public record CaseReviewResponse(
        String requestId,
        String reviewer,
        String decision,
        String notes,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
