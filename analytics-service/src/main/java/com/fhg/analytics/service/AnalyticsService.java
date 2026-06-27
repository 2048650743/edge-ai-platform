package com.fhg.analytics.service;

import com.fhg.analytics.dto.ClusterStat;
import com.fhg.analytics.dto.ModelCompareResponse;
import com.fhg.analytics.dto.RiskStat;
import com.fhg.analytics.dto.TrendPoint;
import com.fhg.analytics.entity.EcgCaseResultEntity;

import java.util.List;

public interface AnalyticsService {
    List<EcgCaseResultEntity> getRiskAlerts(int limit);

    List<TrendPoint> getPatientTrend(String patientId, int limit);

    List<ClusterStat> getClusterStats(int limit);

    List<RiskStat> getRiskStats(int limit);

    ModelCompareResponse getModelStats(int limit);
}
