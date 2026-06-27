package com.fhg.analytics.controller;

import com.fhg.analytics.dto.ClusterStat;
import com.fhg.analytics.dto.ModelCompareResponse;
import com.fhg.analytics.dto.RiskStat;
import com.fhg.analytics.dto.TrendPoint;
import com.fhg.analytics.entity.EcgCaseResultEntity;
import com.fhg.analytics.service.AnalyticsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/cases")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/alerts")
    public ResponseEntity<List<EcgCaseResultEntity>> getAlerts(@RequestParam(required = false, defaultValue = "12") int limit) {
        return ResponseEntity.ok(analyticsService.getRiskAlerts(limit));
    }

    @GetMapping("/trends/{patientId}")
    public ResponseEntity<List<TrendPoint>> getTrends(
            @PathVariable String patientId,
            @RequestParam(required = false, defaultValue = "60") int limit
    ) {
        return ResponseEntity.ok(analyticsService.getPatientTrend(patientId, limit));
    }

    @GetMapping("/clusters")
    public ResponseEntity<List<ClusterStat>> getClusters(
            @RequestParam(required = false, defaultValue = "300") int limit
    ) {
        return ResponseEntity.ok(analyticsService.getClusterStats(limit));
    }

    @GetMapping("/models/stats")
    public ResponseEntity<ModelCompareResponse> getModelStats(
            @RequestParam(required = false, defaultValue = "300") int limit
    ) {
        return ResponseEntity.ok(analyticsService.getModelStats(limit));
    }
}
