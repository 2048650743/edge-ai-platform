package com.fhg.review.dto;

public record CaseReviewRequest(
        String reviewer,
        String decision,
        String notes
) {
}
