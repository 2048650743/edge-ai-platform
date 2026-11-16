package com.fhg.business.controller;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.security.JwtUtils;
import com.fhg.business.service.CaseResultService;
import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

/**
 * 采集记录控制器 - 供移动端患者端使用
 */
@RestController
@RequestMapping("/api/collections")
@Tag(name = "Collection", description = "采集记录接口")
public class CollectionController {
    private static final Logger logger = LoggerFactory.getLogger(CollectionController.class);

    private final CaseResultService caseResultService;
    private final JwtUtils jwtUtils;

    public CollectionController(CaseResultService caseResultService, JwtUtils jwtUtils) {
        this.caseResultService = caseResultService;
        this.jwtUtils = jwtUtils;
    }

    /**
     * 从请求中提取当前用户ID（patientId）
     */
    private String extractPatientId(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new IllegalArgumentException("Missing or invalid Authorization header");
        }
        String token = authHeader.substring(7);
        Claims claims = jwtUtils.extractAllClaims(token);
        // 优先取 patientId claim：APP 注册患者的 patientId（PT-xxx）≠ username；
        // 旧账号（医生端自动建档，username == patientId）无该 claim 时回退 subject
        Object patientId = claims.get("patientId");
        if (patientId != null && !patientId.toString().isBlank()) {
            return patientId.toString();
        }
        String username = claims.getSubject();
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Invalid token: no subject");
        }
        return username;
    }

    /**
     * 开始采集 - 模拟设备上传
     * 实际场景中由设备自动上传，此处为移动端提供模拟接口
     */
    @PostMapping("/start")
    @Operation(summary = "开始采集（模拟设备上传）")
    public ResponseEntity<ApiResult<Map<String, String>>> startCollection(
            @Valid @RequestBody CollectionStartRequest request,
            HttpServletRequest httpRequest) {
        logger.info("Starting collection for device: {}, patient: {}", request.deviceId(), request.patientId());

        try {
            // 从 JWT token 验证当前用户
            String currentPatientId = extractPatientId(httpRequest);

            // 验证请求中的 patientId 是否与当前登录用户一致
            if (!currentPatientId.equals(request.patientId())) {
                return ResponseEntity.status(403).body(ApiResult.failure(403, "Cannot start collection for other patient"));
            }

            // 生成模拟的 ECG 信号数据（10秒，250Hz采样率）
            int samplingRate = 250;
            int durationSeconds = 10;
            int totalSamples = samplingRate * durationSeconds;
            double[][] signal = generateSimulatedEcgSignal(totalSamples, samplingRate);

            // 创建分析请求（模型按 MIT-BIH 212 双导联训练，仅支持 2 通道）
            Map<String, String> metadata = new HashMap<>();
            metadata.put("deviceId", request.deviceId());
            metadata.put("source", "mobile-collection");
            metadata.put("collectionId", UUID.randomUUID().toString());

            AnalyzeRequest analyzeRequest = new AnalyzeRequest(
                    UUID.randomUUID().toString(),
                    request.patientId(),
                    samplingRate,
                    List.of("I", "II"),
                    toSignalList(signal),
                    metadata,
                    "MOBILE_COLLECTION",
                    currentPatientId
            );

            // 执行同步分析
            AnalyzeResponse response = caseResultService.analyzeSync(analyzeRequest).get();

            Map<String, String> result = new HashMap<>();
            result.put("collectionId", metadata.get("collectionId"));
            result.put("caseId", response.requestId());
            result.put("status", "analyzed");

            return ResponseEntity.ok(ApiResult.success(result));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to start collection: {}", e.getMessage());
            return ResponseEntity.status(401).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error starting collection", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "Internal server error: " + e.getMessage()));
        }
    }

    /**
     * 获取患者的采集记录列表
     * 从 JWT token 获取当前用户，只能查看自己的采集记录
     */
    @GetMapping("/patient/{patientId}")
    @Operation(summary = "查询患者采集记录")
    public ResponseEntity<ApiResult<List<CaseResultResponse>>> getCollectionsByPatient(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        logger.info("Fetching collections for patient: {}, page: {}, size: {}", patientId, page, size);

        try {
            // 从 JWT token 获取当前用户
            String currentPatientId = extractPatientId(request);

            // 验证只能查看自己的采集记录
            if (!currentPatientId.equals(patientId)) {
                return ResponseEntity.status(403).body(ApiResult.failure(403, "Cannot view other patient's collections"));
            }

            if (size <= 0 || size > 100) {
                size = 20;
            }
            if (page < 0) {
                page = 0;
            }

            List<CaseResultResponse> collections = caseResultService.getHistoryWithFilters(
                    size, page * size, patientId, null, null, null);

            return ResponseEntity.ok(ApiResult.success(collections));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to fetch collections: {}", e.getMessage());
            return ResponseEntity.status(401).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error fetching collections", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "Internal server error"));
        }
    }

    /**
     * 生成模拟的 ECG 信号
     */
    private double[][] generateSimulatedEcgSignal(int samples, int samplingRate) {
        // 模型仅支持 2 通道（MIT-BIH 212 双导联）
        int leads = 2;
        double[][] signal = new double[leads][samples];

        // 模拟心率 75bpm
        double heartRate = 75.0;
        double rrInterval = 60.0 / heartRate;
        double samplesPerBeat = rrInterval * samplingRate;

        for (int lead = 0; lead < leads; lead++) {
            for (int i = 0; i < samples; i++) {
                double t = i / (double) samplingRate;
                double beatPhase = (i % samplesPerBeat) / samplesPerBeat;

                // 模拟基本的 ECG 波形（P波、QRS波群、T波）
                double pWave = 0.1 * Math.sin(2 * Math.PI * beatPhase * 2);
                double qrsComplex = 0.0;
                if (beatPhase > 0.3 && beatPhase < 0.4) {
                    qrsComplex = 1.0 * Math.sin((beatPhase - 0.3) * 10 * Math.PI);
                }
                double tWave = 0.2 * Math.sin(2 * Math.PI * (beatPhase - 0.6) * 1.5);

                // 添加基线漂移和噪声
                double baseline = 0.05 * Math.sin(2 * Math.PI * t / 5);
                double noise = (Math.random() - 0.5) * 0.02;

                signal[lead][i] = pWave + qrsComplex + tWave + baseline + noise;
            }
        }

        return signal;
    }

    private List<List<Double>> toSignalList(double[][] signal) {
        // ai-inference 契约：signal 形状为 [sample_count, num_channels]（外层采样点数 >= 64），
        // 生成时为 [lead][sample] 布局，此处需转置
        int leads = signal.length;
        int samples = signal[0].length;
        List<List<Double>> result = new ArrayList<>(samples);
        for (int i = 0; i < samples; i++) {
            List<Double> row = new ArrayList<>(leads);
            for (int lead = 0; lead < leads; lead++) {
                row.add(signal[lead][i]);
            }
            result.add(row);
        }
        return result;
    }

    /**
     * 采集开始请求 DTO
     */
    public record CollectionStartRequest(
            @NotBlank String deviceId,
            @NotBlank String patientId
    ) {
    }
}
