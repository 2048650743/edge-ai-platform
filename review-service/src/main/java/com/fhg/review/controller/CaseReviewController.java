package com.fhg.review.controller;

import com.fhg.review.dto.CaseReviewRequest;
import com.fhg.review.dto.CaseReviewResponse;
import com.fhg.review.service.CaseReviewService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/reviews")
public class CaseReviewController {
    private static final Logger logger = LoggerFactory.getLogger(CaseReviewController.class);

    private final CaseReviewService reviewService;

    public CaseReviewController(CaseReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/{requestId}")
    public ResponseEntity<CaseReviewResponse> getByRequestId(@PathVariable String requestId) {
        return reviewService.findByRequestId(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{requestId}")
    public ResponseEntity<CaseReviewResponse> upsert(
            @PathVariable String requestId,
            @Valid @RequestBody CaseReviewRequest request
    ) {
        logger.info("Review submitted for requestId: {}", requestId);
        return ResponseEntity.ok(reviewService.upsert(requestId, request));
    }

    @GetMapping("/batch")
    public ResponseEntity<Map<String, Boolean>> getReviewedStatus(
            @RequestParam("requestIds") List<String> requestIds) {
        logger.debug("Batch checking review status for {} requestIds", requestIds.size());
        Set<String> reviewedIds = reviewService.findReviewedRequestIds(requestIds);
        Map<String, Boolean> result = new java.util.HashMap<>();
        for (String id : requestIds) {
            result.put(id, reviewedIds.contains(id));
        }
        return ResponseEntity.ok(result);
    }
}
