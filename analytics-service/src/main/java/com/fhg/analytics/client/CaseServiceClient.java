package com.fhg.analytics.client;

import com.fhg.analytics.dto.ClusterStat;
import com.fhg.analytics.dto.RiskStat;
import com.fhg.analytics.dto.TrendPoint;
import com.fhg.analytics.entity.EcgCaseResultEntity;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * Case Service Feign 客户端
 * 用于调用 case-service 的病例结果查询接口
 */
@FeignClient(name = "case-service", url = "${case.service.url:http://case-service:8081}")
public interface CaseServiceClient {
    
    /**
     * 获取高风险告警列表（case-service CaseQueryController 内部接口）
     */
    @GetMapping("/api/case/alerts")
    List<EcgCaseResultEntity> getRiskAlerts(@RequestParam(defaultValue = "12") int limit);

    /**
     * 获取患者趋势数据
     */
    @GetMapping("/api/case/trends/{patientId}")
    List<TrendPoint> getPatientTrend(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "60") int limit
    );

    /**
     * 获取聚类统计数据（已聚合）
     */
    @GetMapping("/api/case/clusters")
    List<ClusterStat> getClusterStats(@RequestParam(defaultValue = "300") int limit);

    /**
     * 获取风险级别统计数据（已聚合）
     */
    @GetMapping("/api/case/risks")
    List<RiskStat> getRiskStats(@RequestParam(defaultValue = "300") int limit);

    /**
     * 获取最近的结果列表（原始数据）
     */
    @GetMapping("/api/case/results")
    List<EcgCaseResultEntity> getRecentResults(@RequestParam(defaultValue = "300") int limit);
}
