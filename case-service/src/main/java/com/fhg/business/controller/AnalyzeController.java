package com.fhg.business.controller;

import com.fhg.business.client.AuthServiceClient;
import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.dto.AnalyzeTaskResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.ClusterStat;
import com.fhg.business.dto.ExplainResponse;
import com.fhg.business.dto.SignalResponse;
import com.fhg.business.dto.TrendPoint;
import com.fhg.business.entity.EcgCaseResultEntity;
import com.fhg.business.security.JwtUtils;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.CaseSignalService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/cases")
public class AnalyzeController {
    private static final Logger logger = LoggerFactory.getLogger(AnalyzeController.class);

    /** 患者编号形态：字母开头 + 连字符分段（PHOSP-1 / PGLOB-123 / P-1 / PT-DEMO-001），中文姓名不匹配 */
    private static final Pattern PATIENT_ID_PATTERN =
            Pattern.compile("^[A-Za-z][A-Za-z0-9]*-[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*$");

    private final CaseResultService caseResultService;
    private final CaseSignalService caseSignalService;
    private final JwtUtils jwtUtils;
    private final AuthServiceClient authServiceClient;

    public AnalyzeController(CaseResultService caseResultService, CaseSignalService caseSignalService, JwtUtils jwtUtils, AuthServiceClient authServiceClient) {
        this.caseResultService = caseResultService;
        this.caseSignalService = caseSignalService;
        this.jwtUtils = jwtUtils;
        this.authServiceClient = authServiceClient;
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

    @PostMapping("/analyses")
    public ResponseEntity<AnalyzeResponse> analyzeSync(
            @Valid @RequestBody AnalyzeRequest request,
            HttpServletRequest httpRequest) throws ExecutionException, InterruptedException {
        logger.info("Sync analyze triggered: requestId={}", request.requestId());
        String currentUser = extractCurrentUser(httpRequest);
        AnalyzeRequest enrichedRequest = enrichRequest(request, currentUser);
        AnalyzeResponse response;
        try {
            // 显式超时：略大于推理 Feign readTimeout(30s)，避免线程池异常时请求线程无限阻塞
            response = caseResultService.analyzeSync(enrichedRequest).get(35, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            logger.error("Sync analyze timed out: requestId={}", request.requestId());
            return ResponseEntity.status(org.springframework.http.HttpStatus.GATEWAY_TIMEOUT).body(null);
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/analyses/tasks")
    public ResponseEntity<AnalyzeTaskResponse> analyzeAsync(
            @Valid @RequestBody AnalyzeRequest request,
            HttpServletRequest httpRequest) {
        logger.info("Async analyze triggered: requestId={}", request.requestId());
        String currentUser = extractCurrentUser(httpRequest);
        AnalyzeRequest enrichedRequest = enrichRequest(request, currentUser);
        AnalyzeTaskResponse response = caseResultService.submitAsync(enrichedRequest);
        return ResponseEntity.accepted().body(response);
    }

    private AnalyzeRequest enrichRequest(AnalyzeRequest request, String currentUser) {
        String patientId = request.patientId();

        // 患者编号形态：字母开头 + 连字符分段（PHOSP-1 / PGLOB-123 / P-1 / PT-DEMO-001）。
        // 原先用固定前缀黑名单，演示编号 PT-DEMO-001 会被当成姓名解析到别的患者，导致本次结果不挂在 PT-DEMO-001 名下。
        if (patientId != null && !patientId.isBlank()
                && !PATIENT_ID_PATTERN.matcher(patientId.trim()).matches()) {
            try {
                Map<String, Object> result = authServiceClient.resolvePatient(Map.of("realName", patientId));
                if (result != null) {
                    // 处理重名冲突
                    if (Boolean.TRUE.equals(result.get("conflict"))) {
                        @SuppressWarnings("unchecked")
                        List<Map<String, String>> candidates = (List<Map<String, String>>) result.get("candidates");
                        throw new PatientConflictException(patientId, candidates);
                    }
                    // 唯一匹配
                    if (result.containsKey("patientId")) {
                        String resolvedId = (String) result.get("patientId");
                        logger.info("Resolved patient '{}' -> patientId='{}'", patientId, resolvedId);
                        patientId = resolvedId;
                    }
                }
            } catch (PatientConflictException e) {
                throw e;
            } catch (Exception e) {
                logger.warn("Failed to resolve patient '{}', using raw value: {}", patientId, e.getMessage());
            }
        }

        String sourceType = request.sourceType() != null ? request.sourceType() : "WEB_UPLOAD";
        String createdBy = request.createdBy() != null ? request.createdBy() : currentUser;
        return new AnalyzeRequest(
                request.requestId(),
                patientId,
                request.samplingRate(),
                request.leadNames(),
                request.signal(),
                request.metadata(),
                sourceType,
                createdBy
        );
    }

    @PostMapping("/analyze")
    public ResponseEntity<AnalyzeResponse> analyzeSyncCompatible(
            @Valid @RequestBody AnalyzeRequest request,
            HttpServletRequest httpRequest) throws ExecutionException, InterruptedException {
        return analyzeSync(request, httpRequest);
    }

    @PostMapping("/analyze/async")
    public ResponseEntity<AnalyzeTaskResponse> analyzeAsyncCompatible(
            @Valid @RequestBody AnalyzeRequest request,
            HttpServletRequest httpRequest) {
        return analyzeAsync(request, httpRequest);
    }

    @GetMapping("/{requestId}")
    public ResponseEntity<CaseResultResponse> getByRequestId(@PathVariable String requestId) {
        return caseResultService.findByRequestId(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/history")
    public ResponseEntity<?> getHistory(
            @RequestParam(value = "limit", required = false, defaultValue = "100") int limit,
            @RequestParam(value = "offset", required = false, defaultValue = "0") int offset,
            @RequestParam(value = "patientId", required = false) String patientId,
            @RequestParam(value = "deviceId", required = false) String deviceId,
            @RequestParam(value = "predictedClass", required = false) String predictedClass,
            @RequestParam(value = "riskLevel", required = false) String riskLevel
    ) {
        if (limit <= 0 || limit > 1000) {
            limit = 100;
        }
        if (offset < 0) {
            offset = 0;
        }
        logger.info("getHistory requested: limit={}, offset={}, patientId={}, deviceId={}, predictedClass={}, riskLevel={}",
                limit, offset, patientId, deviceId, predictedClass, riskLevel);
        return ResponseEntity.ok(caseResultService.getHistoryWithFilters(limit, offset, patientId, deviceId, predictedClass, riskLevel));
    }

    @GetMapping("/{requestId}/signal")
    public ResponseEntity<SignalResponse> getSignal(@PathVariable String requestId) {
        SignalResponse response = caseSignalService.getSignalResponse(requestId)
                .orElse(new SignalResponse(requestId, null, List.of(), List.of()));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{requestId}/explain")
    public ResponseEntity<ExplainResponse> getExplain(@PathVariable String requestId) {
        ExplainResponse response = caseSignalService.getExplainResponse(requestId)
                .orElse(new ExplainResponse(requestId, List.of()));
        return ResponseEntity.ok(response);
    }

    /**
     * 更新医生纠正后的诊断结果
     */
    @PutMapping("/{requestId}/final-diagnosis")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<?> updateFinalDiagnosis(
            @PathVariable String requestId,
            @RequestBody Map<String, String> body) {
        logger.info("Updating final diagnosis for requestId: {}", requestId);
        try {
            String finalClass = body.get("finalClass");
            String finalLabel = body.get("finalLabel");
            String finalRiskLevel = body.get("finalRiskLevel");
            String doctorComment = body.get("doctorComment");
            CaseResultResponse response = caseResultService.updateFinalDiagnosis(
                    requestId, finalClass, finalLabel, finalRiskLevel, doctorComment);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            logger.error("Error updating final diagnosis", e);
            return ResponseEntity.status(500).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * 获取高风险告警列表 - 供前端告警中心使用
     */
    @GetMapping("/alerts")
    public ResponseEntity<List<EcgCaseResultEntity>> getRiskAlerts(
            @RequestParam(defaultValue = "12") int limit) {
        logger.debug("Fetching risk alerts with limit: {}", limit);
        List<EcgCaseResultEntity> alerts = caseResultService.getRiskAlerts(limit);
        return ResponseEntity.ok(alerts);
    }

    /**
     * 获取患者趋势数据 - 供前端患者详情页面使用
     */
    @GetMapping("/trends/{patientId}")
    public ResponseEntity<List<TrendPoint>> getPatientTrend(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "60") int limit) {
        logger.info("AnalyzeController.getPatientTrend - patientId: {}, limit: {}", patientId, limit);
        List<TrendPoint> trends = caseResultService.getPatientTrend(patientId, limit);
        logger.info("AnalyzeController.getPatientTrend - returning {} records for patientId: {}", trends.size(), patientId);
        return ResponseEntity.ok(trends);
    }

    /**
     * 获取聚类统计数据 - 供前端数据分析页面使用
     */
    @GetMapping("/clusters")
    public ResponseEntity<List<ClusterStat>> getClusterStats(
            @RequestParam(defaultValue = "300") int limit) {
        logger.debug("Fetching cluster stats with limit: {}", limit);
        List<ClusterStat> clusters = caseResultService.getClusterStats(limit);
        return ResponseEntity.ok(clusters);
    }

    /**
     * 获取患者的病例列表 - 供移动端患者端使用
     */
    @GetMapping("/patient/{patientId}")
    public ResponseEntity<?> getCasesByPatient(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        logger.info("Fetching cases for patient: {}, page: {}, size: {}", patientId, page, size);
        if (size <= 0 || size > 100) {
            size = 20;
        }
        if (page < 0) {
            page = 0;
        }
        List<CaseResultResponse> cases = caseResultService.getHistoryWithFilters(size, page * size, patientId, null, null, null);
        return ResponseEntity.ok(cases);
    }

    /**
     * 获取病例报告 - 供前端和移动端导出使用
     * format=pdf 返回简单文本PDF; format=json 返回JSON数据
     */
    @GetMapping("/{requestId}/report")
    public ResponseEntity<?> getCaseReport(
            @PathVariable String requestId,
            @RequestParam(defaultValue = "pdf") String format) {
        logger.info("Generating report for requestId: {}, format: {}", requestId, format);
        try {
            var resultOpt = caseResultService.findByRequestId(requestId);
            if (resultOpt.isEmpty()) {
                return ResponseEntity.status(404).body(Map.of("error", "Case not found"));
            }
            CaseResultResponse result = resultOpt.get();

            if ("json".equalsIgnoreCase(format)) {
                var signalOpt = caseSignalService.getSignalResponse(requestId);
                var explainOpt = caseSignalService.getExplainResponse(requestId);

                Map<String, Object> report = new java.util.LinkedHashMap<>();
                report.put("requestId", result.requestId());
                report.put("patientId", result.patientId());
                report.put("riskLevel", result.riskLevel());
                report.put("confidence", result.confidence());
                report.put("predictedClass", result.predictedClass());
                report.put("predictedLabel", result.predictedLabel());
                report.put("rejected", result.rejected());
                report.put("status", result.status());
                report.put("createdAt", result.createdAt());
                report.put("analyzedAt", result.updatedAt());

                signalOpt.ifPresent(signal -> report.put("signalInfo", Map.of(
                        "samplingRate", signal.samplingRate() != null ? signal.samplingRate() : 0,
                        "leadCount", signal.leadNames() != null ? signal.leadNames().size() : 0
                )));
                explainOpt.ifPresent(explain -> report.put("explainWindows", explain.windows()));

                return ResponseEntity.ok(report);
            }

            // Generate a simple text-based PDF
            StringBuilder content = new StringBuilder();
            content.append("ECG Diagnosis Report\n");
            content.append("====================\n\n");
            content.append("Request ID: ").append(result.requestId()).append("\n");
            content.append("Patient ID: ").append(result.patientId()).append("\n");
            content.append("Date: ").append(result.createdAt()).append("\n\n");
            content.append("Diagnosis Results\n");
            content.append("-----------------\n");
            content.append("Predicted Class: ").append(result.predictedClass()).append("\n");
            content.append("Predicted Label: ").append(result.predictedLabel()).append("\n");
            content.append("Confidence: ").append(result.confidence()).append("\n");
            content.append("Risk Level: ").append(result.riskLevel()).append("\n");
            content.append("Status: ").append(result.status()).append("\n");
            if (result.rejected() != null && result.rejected()) {
                content.append("WARNING: Result rejected by quality check\n");
            }

            // Build minimal PDF manually
            byte[] pdfBytes = buildSimplePdf(content.toString());

            return ResponseEntity.ok()
                    .header("Content-Type", "application/pdf")
                    .header("Content-Disposition", "attachment; filename=report-" + requestId + ".pdf")
                    .body(pdfBytes);
        } catch (Exception e) {
            logger.error("Error generating report for requestId: {}", requestId, e);
            return ResponseEntity.status(500).body(Map.of("error", "Report generation failed: " + e.getMessage()));
        }
    }

    /**
     * Build a minimal valid PDF with the given text content.
     */
    private byte[] buildSimplePdf(String text) {
        String[] lines = text.split("\n");
        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            body.append("BT\n/F1 10 Tf\n")
               .append(escapePdfString(line)).append(" Tj\nET\n");
        }

        String streamContent = body.toString();
        int streamLength = streamContent.length();

        // Build PDF header and objects first, then compute offsets for xref table
        String pdfHeader = "%PDF-1.4\n";
        String obj1 = "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n";
        String obj2 = "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n";
        String obj3 = "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                + "/Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n";
        String obj4 = "4 0 obj\n<< /Length " + streamLength + " >>\nstream\n"
                + streamContent
                + "endstream\nendobj\n";
        String obj5 = "5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n";

        String pdfBody = obj1 + obj2 + obj3 + obj4 + obj5;
        int offset1 = pdfHeader.length();
        int offset2 = offset1 + obj1.length();
        int offset3 = offset2 + obj2.length();
        int offset4 = offset3 + obj3.length();
        int offset5 = offset4 + obj4.length();

        // Minimal PDF 1.4 structure
        String pdf = pdfHeader
                + pdfBody
                + "xref\n0 6\n0000000000 65535 f \n"
                + String.format("%010d 00000 n \n", offset1)
                + String.format("%010d 00000 n \n", offset2)
                + String.format("%010d 00000 n \n", offset3)
                + String.format("%010d 00000 n \n", offset4)
                + String.format("%010d 00000 n \n", offset5)
                + "trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n0\n%%EOF\n";

        return pdf.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    private String escapePdfString(String s) {
        return "(" + s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ")";
    }

    /**
     * 患者重名冲突 — 返回候选人列表，由前端弹窗让用户选择
     */
    @ExceptionHandler(PatientConflictException.class)
    public ResponseEntity<Map<String, Object>> handlePatientConflict(PatientConflictException e) {
        logger.warn("Patient name conflict for '{}': {} candidates", e.getInputName(), e.getCandidates().size());
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("code", 409);
        body.put("message", e.getMessage());
        body.put("conflict", true);
        body.put("candidates", e.getCandidates());
        return ResponseEntity.status(409).body(body);
    }
}
