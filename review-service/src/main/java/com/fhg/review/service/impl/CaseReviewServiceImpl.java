package com.fhg.review.service.impl;

import com.fhg.review.dto.CaseReviewRequest;
import com.fhg.review.dto.CaseReviewResponse;
import com.fhg.review.entity.EcgCaseReviewEntity;
import com.fhg.review.mapper.EcgCaseReviewMapper;
import com.fhg.review.security.TenantContext;
import com.fhg.review.service.CaseReviewService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class CaseReviewServiceImpl implements CaseReviewService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CaseReviewServiceImpl.class);

    private final EcgCaseReviewMapper reviewMapper;

    public CaseReviewServiceImpl(EcgCaseReviewMapper reviewMapper) {
        this.reviewMapper = reviewMapper;
    }

    @Override
    public Optional<CaseReviewResponse> findByRequestId(String requestId) {
        String tenantId = resolveTenantId();
        EcgCaseReviewEntity entity = isGlobalTenant(tenantId)
                ? reviewMapper.selectByRequestId(requestId)
                : reviewMapper.selectByRequestIdAndTenant(requestId, tenantId);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(mapToResponse(entity));
    }

    @Override
    @Transactional
    public CaseReviewResponse upsert(String requestId, CaseReviewRequest request) {
        String tenantId = resolveTenantId();
        EcgCaseReviewEntity existed = isGlobalTenant(tenantId)
                ? reviewMapper.selectByRequestId(requestId)
                : reviewMapper.selectByRequestIdAndTenant(requestId, tenantId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgCaseReviewEntity entity = existed == null ? new EcgCaseReviewEntity() : existed;
        entity.setRequestId(requestId);
        entity.setTenantId(tenantId);
        entity.setReviewer(normalizeReviewer(request.reviewer()));
        entity.setDecision(normalizeDecision(request.decision()));
        entity.setNotes(request.notes());
        entity.setUpdatedAt(now);
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        
        try {
            if (entity.getId() == null) {
                reviewMapper.insert(entity);
                LOGGER.info("Created review record: requestId={}, reviewer={}", requestId, entity.getReviewer());
            } else {
                int updatedRows = reviewMapper.updateById(entity);
                if (updatedRows == 0) {
                    LOGGER.warn("Concurrent modification detected for requestId: {}", requestId);
                    throw new RuntimeException("Concurrent modification detected: the review data has been updated by another user, please refresh and try again");
                }
                LOGGER.info("Updated review record: requestId={}, reviewer={}", requestId, entity.getReviewer());
            }
        } catch (org.springframework.dao.OptimisticLockingFailureException e) {
            LOGGER.warn("Optimistic locking failure during review upsert for requestId: {}", requestId, e);
            throw new RuntimeException("The review data has been modified by another user. Please refresh and try again.", e);
        }
        return mapToResponse(entity);
    }

    private String normalizeReviewer(String reviewer) {
        if (reviewer == null || reviewer.isBlank()) {
            return "UNKNOWN";
        }
        
        String trimmed = reviewer.trim();
        if (trimmed.length() > 100) {
            LOGGER.warn("Reviewer name exceeds 100 characters: {}, truncating", trimmed.length());
            return trimmed.substring(0, 100);
        }
        return trimmed;
    }

    private String normalizeDecision(String decision) {
        if (decision == null || decision.isBlank()) {
            return "NEEDS_REVIEW";
        }
        return decision.trim();
    }

    private CaseReviewResponse mapToResponse(EcgCaseReviewEntity entity) {
        return new CaseReviewResponse(
                entity.getRequestId(),
                entity.getReviewer(),
                entity.getDecision(),
                entity.getNotes(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private String resolveTenantId() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? "DEFAULT" : tenantId;
    }

    private boolean isGlobalTenant(String tenantId) {
        return "GLOBAL".equalsIgnoreCase(tenantId);
    }

    @Override
    public Set<String> findReviewedRequestIds(List<String> requestIds) {
        if (requestIds == null || requestIds.isEmpty()) {
            return Collections.emptySet();
        }
        String tenantId = resolveTenantId();
        List<String> reviewedIds = isGlobalTenant(tenantId)
                ? reviewMapper.selectReviewedRequestIds(requestIds)
                : reviewMapper.selectReviewedRequestIdsByTenant(tenantId, requestIds);
        return new HashSet<>(reviewedIds);
    }
}
