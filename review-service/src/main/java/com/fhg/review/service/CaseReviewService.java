package com.fhg.review.service;

import com.fhg.review.dto.CaseReviewRequest;
import com.fhg.review.dto.CaseReviewResponse;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface CaseReviewService {
    Optional<CaseReviewResponse> findByRequestId(String requestId);

    CaseReviewResponse upsert(String requestId, CaseReviewRequest request);

    Set<String> findReviewedRequestIds(List<String> requestIds);
}
