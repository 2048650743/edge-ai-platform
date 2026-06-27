package com.fhg.business.controller;

import com.fhg.business.dto.AdviceResponse;
import com.fhg.business.dto.PatientInfoDTO;
import com.fhg.business.dto.ClusterStat;
import com.fhg.business.dto.RiskStat;
import com.fhg.business.dto.TrendPoint;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.entity.EcgCaseResultEntity;
import com.fhg.business.entity.EcgCaseSignalEntity;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.CaseSignalService;
import com.fhg.business.service.CareWorkflowService;
import com.fhg.business.service.PatientService;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Case Query API 控制器 - 为其他微服务提供数据查询 API
 * 内部微服务间调用的 API，不需要 @PreAuthorize
 */
@RestController
@RequestMapping("/api/case")
public class CaseQueryController {
    private static final Logger logger = LoggerFactory.getLogger(CaseQueryController.class);

    private final CaseResultService caseResultService;
    private final CaseSignalService caseSignalService;
    private final CareWorkflowService careWorkflowService;
    private final PatientService patientService;

    public CaseQueryController(CaseResultService caseResultService, CaseSignalService caseSignalService,
                                CareWorkflowService careWorkflowService, PatientService patientService) {
        this.caseResultService = caseResultService;
        this.caseSignalService = caseSignalService;
        this.careWorkflowService = careWorkflowService;
        this.patientService = patientService;
    }

    /**
     * 获取高风险告警列表
     * 用于 analytics-service 调用
     */
    @GetMapping("/alerts")
    public ResponseEntity<List<EcgCaseResultEntity>> getRiskAlerts(
            @RequestParam(defaultValue = "12") int limit) {
        logger.debug("Fetching risk alerts with limit: {}", limit);
        List<EcgCaseResultEntity> alerts = caseResultService.getRiskAlerts(limit);
        return ResponseEntity.ok(alerts);
    }

    /**
     * 获取患者趋势数据
     * 用于 analytics-service 调用
     */
    @GetMapping("/trends/{patientId}")
    public ResponseEntity<List<TrendPoint>> getPatientTrend(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "60") int limit) {
        logger.info("CaseQueryController.getPatientTrend - patientId: {}, limit: {}", patientId, limit);
        List<TrendPoint> trends = caseResultService.getPatientTrend(patientId, limit);
        logger.info("CaseQueryController.getPatientTrend - returning {} records for patientId: {}", trends.size(), patientId);
        return ResponseEntity.ok(trends);
    }

    /**
     * 获取聚类统计数据
     * 用于 analytics-service 调用
     */
    @GetMapping("/clusters")
    public ResponseEntity<List<ClusterStat>> getClusterStats(
            @RequestParam(defaultValue = "300") int limit) {
        logger.debug("Fetching cluster stats with limit: {}", limit);
        List<ClusterStat> clusters = caseResultService.getClusterStats(limit);
        return ResponseEntity.ok(clusters);
    }

    /**
     * 获取风险级别统计数据
     * 用于 analytics-service 调用
     */
    @GetMapping("/risks")
    public ResponseEntity<List<RiskStat>> getRiskStats(
            @RequestParam(defaultValue = "300") int limit) {
        logger.debug("Fetching risk stats with limit: {}", limit);
        List<RiskStat> risks = caseResultService.getRiskStats(limit);
        return ResponseEntity.ok(risks);
    }

    /**
     * 获取最近的结果列表（原始数据）
     * 用于 analytics-service 调用
     */
    @GetMapping("/results")
    public ResponseEntity<List<EcgCaseResultEntity>> getRecentResults(
            @RequestParam(defaultValue = "300") int limit) {
        logger.debug("Fetching recent results with limit: {}", limit);
        List<EcgCaseResultEntity> results = caseResultService.getRecentResults(limit);
        return ResponseEntity.ok(results);
    }

    /**
     * 获取单个病例结果
     * 用于 report-service 调用
     */
    @GetMapping("/results/{requestId}")
    public ResponseEntity<?> getResultByRequestId(@PathVariable String requestId) {
        logger.debug("Fetching result for requestId: {}", requestId);
        return caseResultService.getResultByRequestId(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * 获取信号数据
     * 用于 report-service 调用
     */
    @GetMapping("/signals/{requestId}")
    public ResponseEntity<?> getSignalByRequestId(@PathVariable String requestId) {
        logger.debug("Fetching signal for requestId: {}", requestId);
        return caseSignalService.getSignalEntity(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * 获取患者信息（内部微服务调用）
     */
    @GetMapping("/patient/{patientId}/info")
    public ResponseEntity<?> getPatientInfo(@PathVariable String patientId) {
        try {
            PatientInfoDTO patient = patientService.getPatient(patientId);
            if (patient != null) return ResponseEntity.ok(patient);
            return ResponseEntity.ok(java.util.Map.of("patientId", patientId, "error", "not found"));
        } catch (Exception e) {
            return ResponseEntity.ok(java.util.Map.of("patientId", patientId, "error", e.getMessage()));
        }
    }

    /**
     * 获取医生建议列表（内部微服务调用）
     */
    @GetMapping("/patient/{patientId}/advices")
    public ResponseEntity<?> getPatientAdvices(@PathVariable String patientId) {
        try {
            List<AdviceResponse> advices = careWorkflowService.getPatientAdvices(patientId, 0, 50);
            return ResponseEntity.ok(advices);
        } catch (Exception e) {
            return ResponseEntity.ok(java.util.List.of());
        }
    }

    /**
     * 获取随访计划列表（内部微服务调用）
     */
    @GetMapping("/patient/{patientId}/followups")
    public ResponseEntity<?> getPatientFollowups(@PathVariable String patientId) {
        try {
            List<Map<String, Object>> followups = careWorkflowService.getPatientFollowups(patientId, 0, 50);
            return ResponseEntity.ok(followups);
        } catch (Exception e) {
            return ResponseEntity.ok(java.util.List.of());
        }
}
}
