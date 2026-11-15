package com.fhg.business.controller;

import com.fhg.business.service.CareWorkflowService;
import com.fhg.business.dto.common.ApiResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/worklist")
@Tag(name = "Worklist", description = "医生任务看板接口")
public class WorklistController {

    private final CareWorkflowService careWorkflowService;

    public WorklistController(CareWorkflowService careWorkflowService) {
        this.careWorkflowService = careWorkflowService;
    }

    @GetMapping
    @Operation(summary = "查询工作列表")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<ApiResult<?>> getWorklist(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.getWorklist(status, riskLevel, page, size)));
    }

    @GetMapping("/patient/{patientId}/feedback")
    @Operation(summary = "查询患者反馈汇总")
    public ResponseEntity<ApiResult<?>> getPatientFeedback(@PathVariable String patientId) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.getPatientFeedbackSummary(patientId)));
    }

    @GetMapping("/device/{deviceId}/metrics")
    @Operation(summary = "查询设备指标")
    public ResponseEntity<ApiResult<Map<String, Object>>> getDeviceMetrics(@PathVariable String deviceId) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.getDeviceMetrics(deviceId)));
    }

    @PostMapping("/batch/process")
    @Operation(summary = "批量处理建议")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<ApiResult<?>> batchProcessAdvice(@RequestBody Map<String, Object> request) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.batchProcessAdvice(request)));
    }
}
