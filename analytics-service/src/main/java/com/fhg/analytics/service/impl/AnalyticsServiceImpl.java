package com.fhg.analytics.service.impl;

import com.fhg.analytics.client.CaseServiceClient;
import com.fhg.analytics.dto.ClusterStat;
import com.fhg.analytics.dto.ModelCompareResponse;
import com.fhg.analytics.dto.ModelStat;
import com.fhg.analytics.dto.RiskStat;
import com.fhg.analytics.dto.TrendPoint;
import com.fhg.analytics.entity.EcgCaseResultEntity;
import com.fhg.analytics.service.AnalyticsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AnalyticsServiceImpl implements AnalyticsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AnalyticsServiceImpl.class);
    private static final int DEFAULT_LIMIT_ALERTS = 12;
    private static final int MAX_LIMIT_ALERTS = 200;
    private static final int DEFAULT_LIMIT_TRENDS = 60;
    private static final int MAX_LIMIT_TRENDS = 500;
    private static final int DEFAULT_LIMIT_CLUSTERS = 300;
    private static final int MAX_LIMIT_CLUSTERS = 2000;

    private final CaseServiceClient caseServiceClient;

    public AnalyticsServiceImpl(CaseServiceClient caseServiceClient) {
        this.caseServiceClient = caseServiceClient;
    }

    @Override
    public List<EcgCaseResultEntity> getRiskAlerts(int limit) {
        int safeLimit = clampLimit(limit, DEFAULT_LIMIT_ALERTS, MAX_LIMIT_ALERTS);
        try {
            List<EcgCaseResultEntity> results = caseServiceClient.getRiskAlerts(safeLimit);
            if (results == null || results.isEmpty()) {
                LOGGER.warn("CaseServiceClient.getRiskAlerts returned null/empty, returning empty list");
                return List.of();
            }
            LOGGER.debug("Retrieved {} risk alerts", results.size());
            return results;
        } catch (Exception e) {
            LOGGER.error("Failed to get risk alerts from case-service: {}", e.getMessage(), e);
            return List.of();
        }
    }

    @Override
    public List<TrendPoint> getPatientTrend(String patientId, int limit) {
        if (patientId == null || patientId.isBlank()) {
            throw new IllegalArgumentException("patientId 不能为空");
        }
        int safeLimit = clampLimit(limit, DEFAULT_LIMIT_TRENDS, MAX_LIMIT_TRENDS);
        LOGGER.info("Getting patient trend for patientId: {}, safeLimit: {}", patientId, safeLimit);
        try {
            LOGGER.info("About to call CaseServiceClient.getPatientTrend for patientId: {}", patientId);
            List<TrendPoint> trends = caseServiceClient.getPatientTrend(patientId, safeLimit);
            LOGGER.info("CaseServiceClient returned trend points: {}", trends == null ? "NULL" : trends.size());
            if (trends == null || trends.isEmpty()) {
                LOGGER.warn("CaseServiceClient.getPatientTrend returned null/empty for patientId: {}", patientId);
                return List.of();
            }
            LOGGER.info("Retrieved {} trend points for patientId: {}", trends.size(), patientId);
            return trends;
        } catch (Exception e) {
            LOGGER.error("Failed to get patient trend from case-service for patientId: {}, error: {}", patientId, e.getMessage(), e);
            return List.of();
        }
    }

    @Override
    public List<ClusterStat> getClusterStats(int limit) {
        int safeLimit = clampLimit(limit, DEFAULT_LIMIT_CLUSTERS, MAX_LIMIT_CLUSTERS);
        try {
            List<ClusterStat> stats = caseServiceClient.getClusterStats(safeLimit);
            if (stats == null || stats.isEmpty()) {
                LOGGER.warn("No cluster stats available");
                return List.of();
            }
            LOGGER.debug("Retrieved {} cluster stats", stats.size());
            return stats;
        } catch (Exception e) {
            LOGGER.error("Failed to get cluster stats: {}", e.getMessage(), e);
            return List.of();
        }
    }

    @Override
    public List<RiskStat> getRiskStats(int limit) {
        int safeLimit = clampLimit(limit, DEFAULT_LIMIT_CLUSTERS, MAX_LIMIT_CLUSTERS);
        try {
            List<RiskStat> stats = caseServiceClient.getRiskStats(safeLimit);
            if (stats == null || stats.isEmpty()) {
                LOGGER.warn("No risk stats available");
                return List.of();
            }
            LOGGER.debug("Retrieved {} risk stats", stats.size());
            return stats;
        } catch (Exception e) {
            LOGGER.error("Failed to get risk stats: {}", e.getMessage(), e);
            return List.of();
        }
    }

    @Override
    public ModelCompareResponse getModelStats(int limit) {
        int safeLimit = clampLimit(limit, DEFAULT_LIMIT_CLUSTERS, MAX_LIMIT_CLUSTERS);
        try {
            List<EcgCaseResultEntity> entities = caseServiceClient.getRecentResults(safeLimit);
            if (entities == null || entities.isEmpty()) {
                LOGGER.warn("No model stats available, returning empty response");
                return new ModelCompareResponse(List.of(), null);
            }
            
            Map<String, ModelAccumulator> buckets = entities.stream()
                    .collect(Collectors.toMap(
                            entity -> {
                                String model = entity.getModelVersion();
                                return (model == null || model.isBlank()) ? "unknown" : model;
                            },
                            entity -> {
                                ModelAccumulator acc = new ModelAccumulator();
                                acc.count = 1;
                                acc.confidenceSum = entity.getConfidence() == null ? 0 : entity.getConfidence();
                                acc.highCount = "HIGH".equalsIgnoreCase(entity.getRiskLevel()) ? 1 : 0;
                                return acc;
                            },
                            (acc1, acc2) -> {
                                acc1.count += acc2.count;
                                acc1.confidenceSum += acc2.confidenceSum;
                                acc1.highCount += acc2.highCount;
                                return acc1;
                            }
                    ));
            
            List<ModelStat> models = buckets.entrySet().stream()
                    .map(entry -> {
                        ModelAccumulator acc = entry.getValue();
                        double avg = acc.count == 0 ? 0 : acc.confidenceSum / acc.count;
                        return new ModelStat(entry.getKey(), acc.count, avg, acc.highCount);
                    })
                    .sorted(Comparator.comparingDouble(ModelStat::avgConfidence).reversed())
                    .toList();
            
            ModelStat best = models.isEmpty() ? null : models.get(0);
            LOGGER.info("Retrieved model stats for {} models, best model: {}", models.size(), 
                    best != null ? best.modelVersion() : "N/A");
            return new ModelCompareResponse(models, best);
        } catch (Exception e) {
            LOGGER.error("Failed to get model stats from case-service: {}", e.getMessage(), e);
            return new ModelCompareResponse(List.of(), null);
        }
    }

    private int clampLimit(int limit, int defaultLimit, int maxLimit) {
        if (limit <= 0) {
            LOGGER.debug("Limit <= 0, using default: {}", defaultLimit);
            return defaultLimit;
        }
        if (limit > maxLimit) {
            LOGGER.warn("Limit {} exceeds max {}, clamping to max", limit, maxLimit);
            return maxLimit;
        }
        return limit;
    }

    private int toRiskScore(String riskLevel) {
        if ("HIGH".equalsIgnoreCase(riskLevel)) {
            return 3;
        }
        if ("MEDIUM".equalsIgnoreCase(riskLevel)) {
            return 2;
        }
        return 1;
    }

    private static class ModelAccumulator {
        private long count;
        private long highCount;
        private double confidenceSum;
    }
}
