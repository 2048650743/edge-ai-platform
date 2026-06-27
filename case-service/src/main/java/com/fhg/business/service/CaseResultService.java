package com.fhg.business.service;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.dto.AnalyzeTaskMessage;
import com.fhg.business.dto.AnalyzeTaskResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.ClusterStat;
import com.fhg.business.dto.RiskStat;
import com.fhg.business.dto.TrendPoint;
import com.fhg.business.entity.EcgCaseResultEntity;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public interface CaseResultService {
    AnalyzeTaskResponse submitAsync(AnalyzeRequest request);

    CompletableFuture<AnalyzeResponse> analyzeSync(AnalyzeRequest request);

    void consumeAsyncTask(AnalyzeTaskMessage message);

    Optional<CaseResultResponse> findByRequestId(String requestId);

    List<CaseResultResponse> getHistory(int limit, int offset);

    List<CaseResultResponse> getHistoryWithFilters(int limit, int offset, String patientId, String deviceId, String predictedClass, String riskLevel);

    List<CaseResultResponse> getHistory();

    List<EcgCaseResultEntity> getRiskAlerts(int limit);

    List<TrendPoint> getPatientTrend(String patientId, int limit);

    List<ClusterStat> getClusterStats(int limit);

    List<RiskStat> getRiskStats(int limit);

    Optional<EcgCaseResultEntity> getResultByRequestId(String requestId);

    List<EcgCaseResultEntity> getRecentResults(int limit);

    CaseResultResponse updateFinalDiagnosis(String requestId, String finalClass, String finalLabel, String finalRiskLevel, String doctorComment);
}
