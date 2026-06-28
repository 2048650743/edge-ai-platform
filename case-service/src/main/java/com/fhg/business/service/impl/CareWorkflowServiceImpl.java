package com.fhg.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fhg.business.dto.AdviceRequest;
import com.fhg.business.dto.AdviceResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.FeedbackRequest;
import com.fhg.business.dto.FollowupRequest;
import com.fhg.business.entity.EcgAdviceEntity;
import com.fhg.business.entity.EcgFeedbackEntity;
import com.fhg.business.entity.EcgFollowupEntity;
import com.fhg.business.mapper.EcgAdviceMapper;
import com.fhg.business.mapper.EcgFeedbackMapper;
import com.fhg.business.mapper.EcgFollowupMapper;
import com.fhg.business.security.TenantContext;
import com.fhg.business.service.CareWorkflowService;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.PatientService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class CareWorkflowServiceImpl implements CareWorkflowService {

    private final CaseResultService caseResultService;
    private final EcgAdviceMapper adviceMapper;
    private final EcgFeedbackMapper feedbackMapper;
    private final EcgFollowupMapper followupMapper;
    private final PatientService patientService;

    public CareWorkflowServiceImpl(
            CaseResultService caseResultService,
            EcgAdviceMapper adviceMapper,
            EcgFeedbackMapper feedbackMapper,
            EcgFollowupMapper followupMapper,
            PatientService patientService
    ) {
        this.caseResultService = caseResultService;
        this.adviceMapper = adviceMapper;
        this.feedbackMapper = feedbackMapper;
        this.followupMapper = followupMapper;
        this.patientService = patientService;
    }

    @Override
    @Transactional
    public AdviceResponse createAdvice(AdviceRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String patientId = requirePatientId(request.patientId());
        EcgAdviceEntity entity = new EcgAdviceEntity();
        entity.setAdviceId(UUID.randomUUID().toString());
        entity.setTenantId(resolveTenantId());
        entity.setPatientId(patientId);
        entity.setCaseId(blankToNull(request.caseId()));
        entity.setAdviceType(request.type().name());
        entity.setContent(request.content().trim());
        entity.setPriority(request.priority().name());
        entity.setValidUntil(parseDateTimeOptionalStrict(request.validUntil(), "validUntil is invalid"));
        entity.setStatus(AdviceResponse.AdviceStatus.PENDING.name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        adviceMapper.insert(entity);
        return toAdviceResponse(entity);
    }

    @Override
    public List<AdviceResponse> getPatientAdvices(String patientId, int page, int size) {
        String safePatientId = requirePatientId(patientId);
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size);
        LambdaQueryWrapper<EcgAdviceEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgAdviceEntity::getPatientId, safePatientId)
                .orderByDesc(EcgAdviceEntity::getCreatedAt)
                .last("LIMIT " + safeSize + " OFFSET " + ((long) safePage * safeSize));
        List<EcgAdviceEntity> rows = adviceMapper.selectList(query);
        rows.forEach(this::refreshAdviceStatusByExpiry);
        return rows.stream().map(this::toAdviceResponse).toList();
    }

    @Override
    public Optional<AdviceResponse> getAdvice(String id) {
        EcgAdviceEntity entity = adviceMapper.selectByAdviceId(id);
        if (entity == null) {
            return Optional.empty();
        }
        refreshAdviceStatusByExpiry(entity);
        return Optional.of(toAdviceResponse(entity));
    }

    @Override
    @Transactional
    public Optional<AdviceResponse> acknowledgeAdvice(String id) {
        EcgAdviceEntity entity = adviceMapper.selectByAdviceId(id);
        if (entity == null) {
            return Optional.empty();
        }
        refreshAdviceStatusByExpiry(entity);
        if (!AdviceResponse.AdviceStatus.EXPIRED.name().equals(entity.getStatus())
                && !AdviceResponse.AdviceStatus.COMPLETED.name().equals(entity.getStatus())) {
            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            entity.setStatus(AdviceResponse.AdviceStatus.ACKNOWLEDGED.name());
            if (entity.getAcknowledgedAt() == null) {
                entity.setAcknowledgedAt(now);
            }
            entity.setUpdatedAt(now);
            adviceMapper.updateById(entity);
        }
        return Optional.of(toAdviceResponse(entity));
    }

    @Override
    @Transactional
    public Optional<AdviceResponse> completeAdvice(String id) {
        EcgAdviceEntity entity = adviceMapper.selectByAdviceId(id);
        if (entity == null) {
            return Optional.empty();
        }
        refreshAdviceStatusByExpiry(entity);
        String status = normalize(entity.getStatus());
        if ("EXPIRED".equals(status) || "COMPLETED".equals(status)) {
            return Optional.of(toAdviceResponse(entity));
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        entity.setStatus(AdviceResponse.AdviceStatus.COMPLETED.name());
        entity.setCompletedAt(now);
        entity.setUpdatedAt(now);
        adviceMapper.updateById(entity);
        return Optional.of(toAdviceResponse(entity));
    }

    @Override
    @Transactional
    public Optional<AdviceResponse> cancelAdvice(String id) {
        EcgAdviceEntity entity = adviceMapper.selectByAdviceId(id);
        if (entity == null) {
            return Optional.empty();
        }
        refreshAdviceStatusByExpiry(entity);
        String status = normalize(entity.getStatus());
        if ("EXPIRED".equals(status) || "COMPLETED".equals(status)) {
            return Optional.of(toAdviceResponse(entity));
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        entity.setStatus(AdviceResponse.AdviceStatus.EXPIRED.name());
        entity.setUpdatedAt(now);
        adviceMapper.updateById(entity);
        return Optional.of(toAdviceResponse(entity));
    }

    @Override
    @Transactional
    public Optional<AdviceResponse> updateAdvice(String id, AdviceRequest request) {
        EcgAdviceEntity entity = adviceMapper.selectByAdviceId(id);
        if (entity == null) {
            return Optional.empty();
        }
        refreshAdviceStatusByExpiry(entity);
        if (AdviceResponse.AdviceStatus.COMPLETED.name().equals(entity.getStatus())
                || AdviceResponse.AdviceStatus.EXPIRED.name().equals(entity.getStatus())) {
            throw new IllegalArgumentException("Cannot edit advice in " + entity.getStatus() + " status");
        }
        if (request.type() != null) {
            entity.setAdviceType(request.type().name());
        }
        if (request.content() != null && !request.content().isBlank()) {
            entity.setContent(request.content().trim());
        }
        if (request.priority() != null) {
            entity.setPriority(request.priority().name());
        }
        if (request.validUntil() != null) {
            entity.setValidUntil(parseDateTimeOptionalStrict(request.validUntil(), "validUntil is invalid"));
        }
        entity.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
        adviceMapper.updateById(entity);
        return Optional.of(toAdviceResponse(entity));
    }

    @Override
    @Transactional
    public Map<String, Object> submitFeedback(FeedbackRequest request) {
        String tenantId = resolveTenantId();
        EcgAdviceEntity advice = adviceMapper.selectByTenantAndAdviceId(tenantId, request.adviceId());
        if (advice == null) {
            throw new IllegalArgumentException("Advice not found: " + request.adviceId());
        }
        refreshAdviceStatusByExpiry(advice);
        String adviceStatus = normalize(advice.getStatus());
        if (AdviceResponse.AdviceStatus.EXPIRED.name().equals(adviceStatus)) {
            throw new IllegalStateException("Advice is expired and cannot accept feedback");
        }
        if (AdviceResponse.AdviceStatus.COMPLETED.name().equals(adviceStatus)
                && request.status() != FeedbackRequest.FeedbackStatus.EXECUTED) {
            throw new IllegalStateException("Completed advice only accepts EXECUTED feedback");
        }

        String normalizedReason = blankToNull(request.reason());
        EcgFeedbackEntity latestFeedback = findLatestFeedback(tenantId, advice.getAdviceId());
        if (latestFeedback != null
                && normalize(latestFeedback.getStatus()).equals(request.status().name())
                && equalsNullable(normalizedReason, blankToNull(latestFeedback.getReason()))) {
            Map<String, Object> deduplicated = toFeedbackResult(latestFeedback, advice.getStatus());
            deduplicated.put("deduplicated", true);
            return deduplicated;
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgFeedbackEntity feedback = new EcgFeedbackEntity();
        feedback.setFeedbackId(UUID.randomUUID().toString());
        feedback.setTenantId(tenantId);
        feedback.setAdviceId(advice.getAdviceId());
        feedback.setPatientId(advice.getPatientId());
        feedback.setCaseId(advice.getCaseId());
        feedback.setStatus(request.status().name());
        feedback.setReason(normalizedReason);
        feedback.setCreatedAt(now);
        feedbackMapper.insert(feedback);

        if (request.status() == FeedbackRequest.FeedbackStatus.EXECUTED) {
            advice.setStatus(AdviceResponse.AdviceStatus.COMPLETED.name());
            if (advice.getAcknowledgedAt() == null) {
                advice.setAcknowledgedAt(now);
            }
            advice.setCompletedAt(now);
        } else if (AdviceResponse.AdviceStatus.PENDING.name().equals(advice.getStatus())) {
            advice.setStatus(AdviceResponse.AdviceStatus.ACKNOWLEDGED.name());
            if (advice.getAcknowledgedAt() == null) {
                advice.setAcknowledgedAt(now);
            }
        }
        advice.setUpdatedAt(now);
        adviceMapper.updateById(advice);

        Map<String, Object> result = toFeedbackResult(feedback, advice.getStatus());
        result.put("deduplicated", false);
        return result;
    }

    @Override
    public List<Map<String, Object>> getFeedbackByAdvice(String adviceId) {
        LambdaQueryWrapper<EcgFeedbackEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgFeedbackEntity::getTenantId, resolveTenantId())
                .eq(EcgFeedbackEntity::getAdviceId, adviceId)
                .orderByDesc(EcgFeedbackEntity::getCreatedAt);
        return feedbackMapper.selectList(query).stream().map(this::toFeedbackMap).toList();
    }

    @Override
    public List<Map<String, Object>> getFeedbackByCase(String caseId) {
        LambdaQueryWrapper<EcgFeedbackEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgFeedbackEntity::getTenantId, resolveTenantId())
                .eq(EcgFeedbackEntity::getCaseId, caseId)
                .orderByDesc(EcgFeedbackEntity::getCreatedAt);
        return feedbackMapper.selectList(query).stream().map(this::toFeedbackMap).toList();
    }

    @Override
    @Transactional
    public Map<String, Object> createFollowup(FollowupRequest request) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String patientId = requirePatientId(request.patientId());
        EcgFollowupEntity entity = new EcgFollowupEntity();
        entity.setFollowupId(UUID.randomUUID().toString());
        entity.setTenantId(resolveTenantId());
        entity.setPatientId(patientId);
        entity.setRequestId(request.requestId());
        entity.setTitle(request.title().trim());
        entity.setDescription(blankToNull(request.description()));
        entity.setScheduledAt(parseDateTimeRequired(request.scheduledAt(), "scheduledAt is invalid"));
        entity.setStatus("SCHEDULED");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        followupMapper.insert(entity);
        return toFollowupMap(entity);
    }

    @Override
    @Transactional
    public Optional<Map<String, Object>> updateFollowup(String id, FollowupRequest request) {
        EcgFollowupEntity entity = followupMapper.selectByTenantAndFollowupId(resolveTenantId(), id);
        if (entity == null) {
            return Optional.empty();
        }

        String currentStatus = normalize(entity.getStatus());
        if ("COMPLETED".equals(currentStatus)) {
            throw new IllegalStateException("Completed followup cannot be updated");
        }
        if ("CANCELLED".equals(currentStatus)) {
            throw new IllegalStateException("Cancelled followup cannot be updated");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        entity.setPatientId(requirePatientId(request.patientId()));
        entity.setTitle(request.title().trim());
        entity.setDescription(blankToNull(request.description()));
        entity.setScheduledAt(parseDateTimeRequired(request.scheduledAt(), "scheduledAt is invalid"));
        entity.setUpdatedAt(now);
        followupMapper.updateById(entity);
        return Optional.of(toFollowupMap(entity));
    }

    @Override
    public List<Map<String, Object>> getPatientFollowups(String patientId, int page, int size) {
        String safePatientId = requirePatientId(patientId);
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size);
        LambdaQueryWrapper<EcgFollowupEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgFollowupEntity::getPatientId, safePatientId)
                .orderByDesc(EcgFollowupEntity::getCreatedAt)
                .last("LIMIT " + safeSize + " OFFSET " + ((long) safePage * safeSize));
        return followupMapper.selectList(query).stream().map(this::toFollowupMap).toList();
    }

    @Override
    @Transactional
    public Optional<Map<String, Object>> completeFollowup(String id, String reason) {
        EcgFollowupEntity entity = followupMapper.selectByFollowupId(id);
        if (entity == null) {
            return Optional.empty();
        }
        if ("CANCELLED".equals(normalize(entity.getStatus()))) {
            throw new IllegalStateException("Followup is cancelled and cannot be completed");
        }
        if ("COMPLETED".equals(normalize(entity.getStatus()))) {
            return Optional.of(toFollowupMap(entity));
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        entity.setStatus("COMPLETED");
        entity.setCompletedAt(now);
        entity.setUpdatedAt(now);
        // 不再添加完成原因到描述中
        followupMapper.updateById(entity);
        return Optional.of(toFollowupMap(entity));
    }

    @Override
    @Transactional
    public Optional<Map<String, Object>> cancelFollowup(String id) {
        EcgFollowupEntity entity = followupMapper.selectByTenantAndFollowupId(resolveTenantId(), id);
        if (entity == null) {
            return Optional.empty();
        }
        if ("COMPLETED".equals(normalize(entity.getStatus()))) {
            throw new IllegalStateException("Completed followup cannot be cancelled");
        }
        if ("CANCELLED".equals(normalize(entity.getStatus()))) {
            return Optional.of(toFollowupMap(entity));
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        entity.setStatus("CANCELLED");
        entity.setCancelledAt(now);
        entity.setUpdatedAt(now);
        followupMapper.updateById(entity);
        return Optional.of(toFollowupMap(entity));
    }

    @Override
    public List<Map<String, Object>> getWorklist(String status, String riskLevel, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size);
        String normalizedStatus = normalize(status);
        String normalizedRiskLevel = normalize(riskLevel);

        Map<String, PatientWorkItem> grouped = new LinkedHashMap<>();
        List<CaseResultResponse> caseResults = caseResultService.getHistoryWithFilters(500, 0, null, null, null, riskLevel);
        for (CaseResultResponse result : caseResults) {
            if (result.patientId() == null || result.patientId().isBlank()) {
                continue;
            }
            PatientWorkItem current = grouped.get(result.patientId());
            if (current == null || isAfter(result.createdAt(), current.latestResultAt)) {
                PatientWorkItem item = new PatientWorkItem();
                item.patientId = result.patientId();
                item.deviceId = result.deviceId();
                item.latestCaseId = result.requestId();
                item.riskLevel = result.finalRiskLevel() != null && !result.finalRiskLevel().isBlank()
                        ? result.finalRiskLevel() : result.riskLevel();
                item.latestResultAt = result.createdAt();
                grouped.put(item.patientId, item);
            }
        }

        LambdaQueryWrapper<EcgAdviceEntity> adviceQuery = new LambdaQueryWrapper<>();
        adviceQuery.eq(EcgAdviceEntity::getTenantId, resolveTenantId());
        List<EcgAdviceEntity> advices = adviceMapper.selectList(adviceQuery);
        for (EcgAdviceEntity advice : advices) {
            refreshAdviceStatusByExpiry(advice);
            PatientWorkItem item = grouped.computeIfAbsent(advice.getPatientId(), key -> {
                PatientWorkItem created = new PatientWorkItem();
                created.patientId = key;
                return created;
            });
            item.adviceCount++;
            if (AdviceResponse.AdviceStatus.PENDING.name().equals(advice.getStatus())
                    || AdviceResponse.AdviceStatus.ACKNOWLEDGED.name().equals(advice.getStatus())) {
                item.pendingAdviceCount++;
                item.pendingAdviceIds.add(advice.getAdviceId());
            }
            if (item.latestAdviceAt == null || (advice.getCreatedAt() != null && advice.getCreatedAt().isAfter(item.latestAdviceAt))) {
                item.latestAdviceAt = advice.getCreatedAt();
            }
        }

        // Also include followups in worklist
        LambdaQueryWrapper<EcgFollowupEntity> followupQuery = new LambdaQueryWrapper<>();
        followupQuery.eq(EcgFollowupEntity::getTenantId, resolveTenantId());
        List<EcgFollowupEntity> followups = followupMapper.selectList(followupQuery);
        for (EcgFollowupEntity followup : followups) {
            PatientWorkItem item = grouped.computeIfAbsent(followup.getPatientId(), key -> {
                PatientWorkItem created = new PatientWorkItem();
                created.patientId = key;
                return created;
            });
            item.followupCount++;
            if ("SCHEDULED".equals(followup.getStatus())) {
                item.pendingFollowupCount++;
            }
        }

        return grouped.values().stream()
                .filter(item -> normalizedRiskLevel == null || normalizedRiskLevel.equals(normalize(item.riskLevel)))
                .peek(item -> item.status = (item.pendingAdviceCount > 0 || item.pendingFollowupCount > 0) ? "PENDING" : "COMPLETED")
                .filter(item -> normalizedStatus == null || normalizedStatus.equals(normalize(item.status)))
                .peek(item -> item.patientName = patientService.getPatientName(item.patientId))
                .sorted(Comparator.comparingInt((PatientWorkItem item) -> riskScore(item.riskLevel)).reversed()
                        .thenComparing((PatientWorkItem item) -> item.pendingAdviceCount + item.pendingFollowupCount, Comparator.reverseOrder())
                        .thenComparing((PatientWorkItem item) -> item.latestResultAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .skip((long) safePage * safeSize)
                .limit(safeSize)
                .map(this::toWorkItemMap)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    public List<Map<String, Object>> getPatientFeedbackSummary(String patientId) {
        String safePatientId = requirePatientId(patientId);
        LambdaQueryWrapper<EcgFeedbackEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgFeedbackEntity::getTenantId, resolveTenantId())
                .eq(EcgFeedbackEntity::getPatientId, safePatientId);
        Map<String, Long> grouped = feedbackMapper.selectList(query).stream()
                .collect(Collectors.groupingBy(EcgFeedbackEntity::getStatus, LinkedHashMap::new, Collectors.counting()));
        return grouped.entrySet().stream().map(entry -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("patientId", safePatientId);
            row.put("status", entry.getKey());
            row.put("count", entry.getValue());
            return row;
        }).toList();
    }

    @Override
    public Map<String, Object> getDeviceMetrics(String deviceId) {
        String safeDeviceId = requireCode(deviceId, "deviceId", 80);
        List<CaseResultResponse> history = caseResultService.getHistoryWithFilters(500, 0, null, safeDeviceId, null, null);
        int totalUploads = history.size();
        OffsetDateTime latestUploadAt = history.stream()
                .map(CaseResultResponse::createdAt)
                .filter(value -> value != null)
                .max(Comparator.naturalOrder())
                .orElse(null);
        long highRiskCount = history.stream()
                .filter(item -> "HIGH".equalsIgnoreCase(item.riskLevel()))
                .count();
        double highRiskRatio = totalUploads == 0 ? 0.0 : (double) highRiskCount / totalUploads;
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("deviceId", safeDeviceId);
        response.put("totalUploads", totalUploads);
        response.put("highRiskCount", highRiskCount);
        response.put("highRiskRatio", highRiskRatio);
        response.put("latestUploadAt", latestUploadAt);
        response.put("estimatedOnlineMinutes", Math.max(0, totalUploads * 12));
        response.put("estimatedOfflineMinutes", Math.max(0, 24 * 60 - totalUploads * 12));
        return response;
    }

    @Override
    @Transactional
    public Map<String, Object> batchProcessAdvice(Map<String, Object> request) {
        List<String> adviceIds = extractStringList(request.get("adviceIds"));
        String action = normalize(request.get("action"));
        if (adviceIds.isEmpty()) {
            throw new IllegalArgumentException("adviceIds cannot be empty");
        }
        if (action == null) {
            action = "ACKNOWLEDGE";
        }
        if (!"ACKNOWLEDGE".equals(action) && !"COMPLETE".equals(action)) {
            throw new IllegalArgumentException("action must be ACKNOWLEDGE or COMPLETE");
        }

        String tenantId = resolveTenantId();
        int updated = 0;
        int unchanged = 0;
        List<String> notFound = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        for (String adviceId : adviceIds) {
            EcgAdviceEntity advice = adviceMapper.selectByTenantAndAdviceId(tenantId, adviceId);
            if (advice == null) {
                notFound.add(adviceId);
                continue;
            }
            refreshAdviceStatusByExpiry(advice);
            if ("COMPLETE".equals(action)) {
                if (AdviceResponse.AdviceStatus.EXPIRED.name().equals(normalize(advice.getStatus()))) {
                    rejected.add(adviceId);
                    continue;
                }
                if (AdviceResponse.AdviceStatus.COMPLETED.name().equals(normalize(advice.getStatus()))) {
                    unchanged++;
                    continue;
                }
                advice.setStatus(AdviceResponse.AdviceStatus.COMPLETED.name());
                if (advice.getAcknowledgedAt() == null) {
                    advice.setAcknowledgedAt(now);
                }
                advice.setCompletedAt(now);
            } else if ("ACKNOWLEDGE".equals(action)
                    && AdviceResponse.AdviceStatus.PENDING.name().equals(advice.getStatus())) {
                advice.setStatus(AdviceResponse.AdviceStatus.ACKNOWLEDGED.name());
                advice.setAcknowledgedAt(now);
            } else {
                unchanged++;
                continue;
            }
            advice.setUpdatedAt(now);
            adviceMapper.updateById(advice);
            updated++;
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("action", action);
        response.put("requested", adviceIds.size());
        response.put("updated", updated);
        response.put("unchanged", unchanged);
        response.put("notFound", notFound);
        response.put("rejected", rejected);
        return response;
    }

    private Map<String, Object> toFeedbackResult(EcgFeedbackEntity feedback, String adviceStatus) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", feedback.getFeedbackId());
        result.put("adviceId", feedback.getAdviceId());
        result.put("patientId", feedback.getPatientId());
        result.put("caseId", feedback.getCaseId());
        result.put("status", feedback.getStatus());
        result.put("reason", feedback.getReason());
        result.put("createdAt", feedback.getCreatedAt());
        result.put("adviceStatus", adviceStatus);
        result.put("message", "Feedback submitted");
        return result;
    }

    private Map<String, Object> toFeedbackMap(EcgFeedbackEntity entity) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", entity.getFeedbackId());
        row.put("adviceId", entity.getAdviceId());
        row.put("patientId", entity.getPatientId());
        row.put("caseId", entity.getCaseId());
        row.put("status", entity.getStatus());
        row.put("reason", entity.getReason());
        row.put("createdAt", entity.getCreatedAt());
        return row;
    }

    private Map<String, Object> toFollowupMap(EcgFollowupEntity entity) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", entity.getFollowupId());
        row.put("patientId", entity.getPatientId());
        row.put("requestId", entity.getRequestId());
        row.put("title", entity.getTitle());
        row.put("description", entity.getDescription());
        row.put("scheduledAt", entity.getScheduledAt());
        row.put("status", entity.getStatus());
        row.put("createdAt", entity.getCreatedAt());
        row.put("completedAt", entity.getCompletedAt());
        row.put("cancelledAt", entity.getCancelledAt());
        return row;
    }

    private Map<String, Object> toWorkItemMap(PatientWorkItem item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("patientId", item.patientId);
        row.put("patientName", item.patientName);
        row.put("deviceId", item.deviceId);
        row.put("latestCaseId", item.latestCaseId);
        row.put("riskLevel", item.riskLevel == null ? "UNKNOWN" : item.riskLevel);
        row.put("status", item.status);
        row.put("adviceCount", item.adviceCount);
        row.put("pendingAdviceCount", item.pendingAdviceCount);
        row.put("pendingAdviceIds", item.pendingAdviceIds);
        row.put("followupCount", item.followupCount);
        row.put("pendingFollowupCount", item.pendingFollowupCount);
        row.put("latestResultAt", item.latestResultAt);
        row.put("latestAdviceAt", item.latestAdviceAt);
        return row;
    }

    private AdviceResponse toAdviceResponse(EcgAdviceEntity entity) {
        return new AdviceResponse(
                entity.getAdviceId(),
                entity.getPatientId(),
                entity.getCaseId(),
                AdviceResponse.AdviceType.valueOf(entity.getAdviceType()),
                entity.getContent(),
                AdviceResponse.Priority.valueOf(entity.getPriority()),
                toStringDateTime(entity.getValidUntil()),
                AdviceResponse.AdviceStatus.valueOf(entity.getStatus()),
                toLocalDateTime(entity.getCreatedAt()),
                toLocalDateTime(entity.getAcknowledgedAt()),
                toLocalDateTime(entity.getCompletedAt())
        );
    }

    private void refreshAdviceStatusByExpiry(EcgAdviceEntity entity) {
        if (entity == null || entity.getValidUntil() == null) {
            return;
        }
        if (AdviceResponse.AdviceStatus.COMPLETED.name().equals(entity.getStatus())) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (now.isAfter(entity.getValidUntil())
                && !AdviceResponse.AdviceStatus.EXPIRED.name().equals(entity.getStatus())) {
            entity.setStatus(AdviceResponse.AdviceStatus.EXPIRED.name());
            entity.setUpdatedAt(now);
            adviceMapper.updateById(entity);
        }
    }

    private String resolveTenantId() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? "DEFAULT" : tenantId;
    }

    private String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalize(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text.toUpperCase(Locale.ROOT);
    }

    private int clampSize(int size) {
        if (size < 1) {
            return 20;
        }
        return Math.min(size, 100);
    }

    private String requirePatientId(String patientId) {
        return requireCode(patientId, "patientId", 80);
    }

    private String requireCode(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be empty");
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(fieldName + " length exceeds " + maxLength);
        }
        return normalized;
    }

    private OffsetDateTime parseDateTimeOptionalStrict(String value, String errorMessage) {
        if (value == null || value.isBlank()) {
            return null;
        }
        OffsetDateTime parsed = parseDateTimeNullable(value);
        if (parsed == null) {
            throw new IllegalArgumentException(errorMessage);
        }
        return parsed;
    }

    private EcgFeedbackEntity findLatestFeedback(String tenantId, String adviceId) {
        LambdaQueryWrapper<EcgFeedbackEntity> query = new LambdaQueryWrapper<>();
        query.eq(EcgFeedbackEntity::getTenantId, tenantId)
                .eq(EcgFeedbackEntity::getAdviceId, adviceId)
                .orderByDesc(EcgFeedbackEntity::getCreatedAt)
                .last("LIMIT 1");
        return feedbackMapper.selectOne(query);
    }

    private boolean equalsNullable(String left, String right) {
        if (left == null) {
            return right == null;
        }
        return left.equals(right);
    }

    private OffsetDateTime parseDateTimeNullable(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(value).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private OffsetDateTime parseDateTimeRequired(String value, String errorMessage) {
        OffsetDateTime parsed = parseDateTimeNullable(value);
        if (parsed == null) {
            throw new IllegalArgumentException(errorMessage);
        }
        return parsed;
    }

    private LocalDateTime toLocalDateTime(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    private String toStringDateTime(OffsetDateTime value) {
        return value == null ? null : value.withOffsetSameInstant(ZoneOffset.UTC).toString();
    }

    private boolean isAfter(OffsetDateTime left, OffsetDateTime right) {
        if (left == null) {
            return false;
        }
        if (right == null) {
            return true;
        }
        return left.isAfter(right);
    }

    private int riskScore(String riskLevel) {
        String value = normalize(riskLevel);
        if ("HIGH".equals(value)) {
            return 3;
        }
        if ("MEDIUM".equals(value)) {
            return 2;
        }
        if ("LOW".equals(value)) {
            return 1;
        }
        return 0;
    }

    @SuppressWarnings("unchecked")
    private List<String> extractStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (item == null) {
                continue;
            }
            String text = item.toString().trim();
            if (!text.isEmpty()) {
                result.add(text);
            }
        }
        return result;
    }

    private static final class PatientWorkItem {
        private String patientId;
        private String patientName;
        private String deviceId;
        private String latestCaseId;
        private String riskLevel;
        private String status;
        private int adviceCount;
        private int pendingAdviceCount;
        private List<String> pendingAdviceIds = new ArrayList<>();
        private int followupCount;
        private int pendingFollowupCount;
        private OffsetDateTime latestResultAt;
        private OffsetDateTime latestAdviceAt;
    }
}
