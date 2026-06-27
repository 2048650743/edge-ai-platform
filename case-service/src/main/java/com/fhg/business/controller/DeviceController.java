package com.fhg.business.controller;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.dto.CaseResultResponse;
import com.fhg.business.dto.DeviceBindRequest;
import com.fhg.business.dto.DeviceBindingResponse;
import com.fhg.business.dto.SimulatedDeviceUploadRequest;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.security.JwtUtils;
import com.fhg.business.service.CaseResultService;
import com.fhg.business.service.DeviceBindingService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@RestController
@RequestMapping("/api/devices")
public class DeviceController {
    private static final Logger logger = LoggerFactory.getLogger(DeviceController.class);

    private final DeviceBindingService deviceBindingService;
    private final CaseResultService caseResultService;
    private final JwtUtils jwtUtils;

    public DeviceController(DeviceBindingService deviceBindingService, CaseResultService caseResultService, JwtUtils jwtUtils) {
        this.deviceBindingService = deviceBindingService;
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
        
        // 优先从 token 中提取 patientId
        String patientId = jwtUtils.extractPatientId(token);
        if (patientId != null && !patientId.isBlank()) {
            return patientId;
        }
        
        // 如果没有 patientId，则使用 username 作为 fallback
        Claims claims = jwtUtils.extractAllClaims(token);
        String username = claims.getSubject();
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Invalid token: no subject");
        }
        return username;
    }

    @PostMapping("/bind")
    public ResponseEntity<DeviceBindingResponse> bindDevice(@Valid @RequestBody DeviceBindRequest request) {
        DeviceBindingResponse response = deviceBindingService.bindDevice(request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{deviceId}/binding")
    public ResponseEntity<DeviceBindingResponse> getBinding(@PathVariable String deviceId) {
        return deviceBindingService.findByDeviceId(deviceId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/patients/{patientId}/bindings")
    public ResponseEntity<List<DeviceBindingResponse>> listPatientBindings(@PathVariable String patientId) {
        return ResponseEntity.ok(deviceBindingService.listByPatientId(patientId));
    }

    @GetMapping("/{deviceId}/history")
    public ResponseEntity<List<CaseResultResponse>> getDeviceHistory(
            @PathVariable String deviceId,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit,
            @RequestParam(value = "offset", required = false, defaultValue = "0") int offset) {
        return ResponseEntity.ok(caseResultService.getHistoryWithFilters(limit, offset, null, deviceId, null, null));
    }

    @PostMapping("/{deviceId}/simulated-upload")
    public ResponseEntity<AnalyzeResponse> simulatedUpload(
            @PathVariable String deviceId,
            @Valid @RequestBody SimulatedDeviceUploadRequest request) throws ExecutionException, InterruptedException {
        Map<String, String> metadata = request.metadata() != null ? new HashMap<>(request.metadata()) : new HashMap<>();
        metadata.put("deviceId", deviceId);
        metadata.putIfAbsent("source", "simulated-edge-upload");

        AnalyzeRequest analyzeRequest = new AnalyzeRequest(
                UUID.randomUUID().toString(),
                request.patientId(),
                request.samplingRate(),
                request.leadNames(),
                request.signal(),
                metadata
        );
        logger.info("simulatedUpload accepted: deviceId={}, patientId={}", deviceId, request.patientId());
        AnalyzeResponse response = caseResultService.analyzeSync(analyzeRequest).get();
        return ResponseEntity.ok(response);
    }

    /**
     * 获取设备列表 - 供移动端使用
     * 返回当前登录用户绑定的所有设备
     */
    @GetMapping
    public ResponseEntity<ApiResult<List<DeviceBindingResponse>>> getDevices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        logger.info("Fetching devices: page={}, size={}", page, size);

        try {
            // 从 JWT token 获取当前用户ID
            String patientId = extractPatientId(request);

            // 查询该用户绑定的设备
            List<DeviceBindingResponse> devices = deviceBindingService.listByPatientIdWithPagination(patientId, page, size);

            return ResponseEntity.ok(ApiResult.success(devices));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to fetch devices: {}", e.getMessage());
            return ResponseEntity.status(401).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error fetching devices", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "Internal server error"));
        }
    }

    /**
     * 解绑设备 - 供移动端使用
     */
    @DeleteMapping("/{deviceId}")
    public ResponseEntity<ApiResult<Map<String, String>>> unbindDevice(
            @PathVariable String deviceId,
            HttpServletRequest request) {
        logger.info("Unbinding device: {}", deviceId);

        try {
            // 从 JWT token 获取当前用户ID
            String patientId = extractPatientId(request);

            // 执行解绑操作
            boolean success = deviceBindingService.unbindDevice(deviceId, patientId);

            if (success) {
                Map<String, String> result = new HashMap<>();
                result.put("message", "Device unbound successfully");
                result.put("deviceId", deviceId);
                return ResponseEntity.ok(ApiResult.success(result));
            } else {
                return ResponseEntity.status(404).body(ApiResult.failure(404, "Device not found or not owned by current user"));
            }
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to unbind device: {}", e.getMessage());
            return ResponseEntity.status(401).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error unbinding device", e);
            return ResponseEntity.status(500).body(ApiResult.failure(500, "Internal server error"));
        }
    }
}

