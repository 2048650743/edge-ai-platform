package com.fhg.business.controller;

import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.DiagnosisRecordDTO;
import com.fhg.business.dto.DiagnosisRequest;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.security.JwtUtils;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.DiagnosisRecordService;
import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/diagnosis")
@Tag(name = "Diagnosis", description = "诊断管理接口")
public class DiagnosisController {
    private static final Logger logger = LoggerFactory.getLogger(DiagnosisController.class);
    
    private final DiagnosisRecordService diagnosisRecordService;
    private final CaseResultService caseResultService;
    private final JwtUtils jwtUtils;

    public DiagnosisController(DiagnosisRecordService diagnosisRecordService, CaseResultService caseResultService, JwtUtils jwtUtils) {
        this.diagnosisRecordService = diagnosisRecordService;
        this.caseResultService = caseResultService;
        this.jwtUtils = jwtUtils;
    }

    private String extractCurrentUser(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring(7);
        Claims claims = jwtUtils.extractAllClaims(token);
        return claims.getSubject();
    }

    /** 用 ecg_case_result 的纠正后诊断填充 DiagnosisRecordDTO */
    private void enrichWithFinalDiagnosis(DiagnosisRecordDTO dto) {
        if (dto == null || dto.getRequestId() == null) return;
        try {
            var caseOpt = caseResultService.findByRequestId(dto.getRequestId());
            if (caseOpt.isPresent()) {
                CaseResultResponse c = caseOpt.get();
                if (c.finalClass() != null) dto.setFinalClass(c.finalClass());
                if (c.finalLabel() != null) dto.setFinalLabel(c.finalLabel());
                if (c.finalRiskLevel() != null) dto.setFinalRiskLevel(c.finalRiskLevel());
            }
        } catch (Exception e) {
            logger.debug("Failed to enrich diagnosis with final fields: {}", e.getMessage());
        }
    }

    @PostMapping
    @Operation(summary = "创建诊断记录（初诊或复诊）")
    public ResponseEntity<ApiResult<DiagnosisRecordDTO>> createDiagnosis(
            @Valid @RequestBody DiagnosisRequest request,
            HttpServletRequest httpRequest) {
        logger.info("Creating diagnosis record: requestId={}, stage={}", request.getRequestId(), request.getDiagnosisStage());
        
        try {
            String currentUser = extractCurrentUser(httpRequest);
            DiagnosisRecordDTO dto = new DiagnosisRecordDTO();
            dto.setRequestId(request.getRequestId());
            dto.setPatientId(request.getPatientId());
            dto.setDiagnosisStage(request.getDiagnosisStage() != null ? request.getDiagnosisStage() : "INITIAL");
            dto.setPredictedClass(request.getPredictedClass());
            dto.setPredictedLabel(request.getPredictedLabel());
            dto.setConfidence(request.getConfidence());
            dto.setRiskLevel(request.getRiskLevel());
            dto.setRejected(request.getRejected() != null ? request.getRejected() : false);
            dto.setDoctorComment(request.getDoctorComment());
            dto.setRecommendedAction(request.getRecommendedAction());
            dto.setDoctorName(request.getDoctorName() != null ? request.getDoctorName() : currentUser);
            
            DiagnosisRecordDTO result = diagnosisRecordService.createDiagnosisRecord(dto);
            return ResponseEntity.ok(ApiResult.success(result));
        } catch (Exception e) {
            logger.error("Error creating diagnosis record", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "创建诊断记录失败: " + e.getMessage()));
        }
    }

    @PostMapping("/{requestId}/initial")
    @Operation(summary = "人工初诊")
    public ResponseEntity<ApiResult<DiagnosisRecordDTO>> initialDiagnosis(
            @PathVariable String requestId,
            @Valid @RequestBody DiagnosisRequest request,
            HttpServletRequest httpRequest) {
        logger.info("Performing initial diagnosis for requestId: {}", requestId);
        
        try {
            String currentUser = extractCurrentUser(httpRequest);
            DiagnosisRecordDTO latest = diagnosisRecordService.getLatestDiagnosisRecord(requestId);
            if (latest == null) {
                return ResponseEntity.status(404).body(ApiResult.failure(404, "未找到病例记录"));
            }
            
            DiagnosisRecordDTO newRecord = new DiagnosisRecordDTO();
            newRecord.setRequestId(requestId);
            newRecord.setPatientId(latest.getPatientId());
            newRecord.setDiagnosisStage("INITIAL");
            newRecord.setPredictedClass(request.getPredictedClass() != null ? request.getPredictedClass() : latest.getPredictedClass());
            newRecord.setPredictedLabel(request.getPredictedLabel() != null ? request.getPredictedLabel() : latest.getPredictedLabel());
            newRecord.setConfidence(request.getConfidence() != null ? request.getConfidence() : latest.getConfidence());
            newRecord.setRiskLevel(request.getRiskLevel() != null ? request.getRiskLevel() : latest.getRiskLevel());
            newRecord.setRejected(request.getRejected() != null ? request.getRejected() : latest.getRejected());
            newRecord.setDoctorComment(request.getDoctorComment());
            newRecord.setRecommendedAction(request.getRecommendedAction());
            newRecord.setDoctorName(request.getDoctorName() != null ? request.getDoctorName() : currentUser);
            
            DiagnosisRecordDTO result = diagnosisRecordService.createDiagnosisRecord(newRecord);
            return ResponseEntity.ok(ApiResult.success(result));
        } catch (Exception e) {
            logger.error("Error performing initial diagnosis", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "初诊失败: " + e.getMessage()));
        }
    }

    @PostMapping("/{requestId}/review")
    @Operation(summary = "人工复核/复诊")
    public ResponseEntity<ApiResult<DiagnosisRecordDTO>> reviewDiagnosis(
            @PathVariable String requestId,
            @Valid @RequestBody DiagnosisRequest request,
            HttpServletRequest httpRequest) {
        logger.info("Performing review diagnosis for requestId: {}", requestId);
        
        try {
            String currentUser = extractCurrentUser(httpRequest);
            DiagnosisRecordDTO result = diagnosisRecordService.updateDoctorComment(
                    requestId,
                    request.getDoctorComment(),
                    request.getRecommendedAction(),
                    request.getDoctorName() != null ? request.getDoctorName() : currentUser,
                    "REVIEW"
            );
            return ResponseEntity.ok(ApiResult.success(result));
        } catch (Exception e) {
            logger.error("Error performing review diagnosis", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "复核失败: " + e.getMessage()));
        }
    }

    @GetMapping("/{requestId}")
    @Operation(summary = "获取病例的所有诊断记录")
    public ResponseEntity<ApiResult<List<DiagnosisRecordDTO>>> getDiagnosisRecords(@PathVariable String requestId) {
        try {
            List<DiagnosisRecordDTO> records = diagnosisRecordService.getDiagnosisRecordsByRequestId(requestId);
            records.forEach(this::enrichWithFinalDiagnosis);
            return ResponseEntity.ok(ApiResult.success(records));
        } catch (Exception e) {
            logger.error("Error getting diagnosis records", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "获取诊断记录失败: " + e.getMessage()));
        }
    }

    @GetMapping("/{requestId}/latest")
    @Operation(summary = "获取病例的最新诊断记录")
    public ResponseEntity<ApiResult<DiagnosisRecordDTO>> getLatestDiagnosisRecord(@PathVariable String requestId) {
        try {
            DiagnosisRecordDTO record = diagnosisRecordService.getLatestDiagnosisRecord(requestId);
            if (record == null) {
                return ResponseEntity.status(404).body(ApiResult.failure(404, "未找到诊断记录"));
            }
            enrichWithFinalDiagnosis(record);
            return ResponseEntity.ok(ApiResult.success(record));
        } catch (Exception e) {
            logger.error("Error getting latest diagnosis record", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "获取最新诊断记录失败: " + e.getMessage()));
        }
    }

    @GetMapping("/patient/{patientId}")
    @Operation(summary = "获取患者的所有诊断历史")
    public ResponseEntity<ApiResult<List<DiagnosisRecordDTO>>> getPatientDiagnosisHistory(@PathVariable String patientId) {
        try {
            List<DiagnosisRecordDTO> records = diagnosisRecordService.getPatientDiagnosisHistory(patientId);
            records.forEach(this::enrichWithFinalDiagnosis);
            return ResponseEntity.ok(ApiResult.success(records));
        } catch (Exception e) {
            logger.error("Error getting patient diagnosis history", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "获取诊断历史失败: " + e.getMessage()));
        }
    }
}
