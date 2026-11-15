package com.fhg.business.controller;

import com.fhg.business.dto.AdviceRequest;
import com.fhg.business.dto.AdviceResponse;
import com.fhg.business.dto.common.ApiResult;
import com.fhg.business.security.JwtUtils;
import com.fhg.business.service.CareWorkflowService;
import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/advice")
@Tag(name = "Advice", description = "Closed-loop advice API")
public class AdviceController {

    private static final Logger logger = LoggerFactory.getLogger(AdviceController.class);

    private final CareWorkflowService careWorkflowService;
    private final JwtUtils jwtUtils;

    public AdviceController(CareWorkflowService careWorkflowService, JwtUtils jwtUtils) {
        this.careWorkflowService = careWorkflowService;
        this.jwtUtils = jwtUtils;
    }

    private Claims extractClaims(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new IllegalArgumentException("Missing or invalid Authorization header");
        }
        String token = authHeader.substring(7);
        return jwtUtils.extractAllClaims(token);
    }

    private String extractCurrentUserId(HttpServletRequest request) {
        Claims claims = extractClaims(request);
        String username = claims.getSubject();
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("Invalid token: no subject");
        }
        return username;
    }

    private String extractPatientId(HttpServletRequest request) {
        Claims claims = extractClaims(request);
        Object value = claims.get("patientId");
        return value == null ? null : value.toString();
    }

    private boolean isDoctorOrAdmin(Claims claims) {
        String role = claims.get("role", String.class);
        if (isPrivilegedRole(role)) {
            return true;
        }
        Object rawRoles = claims.get("roles");
        if (rawRoles instanceof List<?> roleList) {
            for (Object item : roleList) {
                if (isPrivilegedRole(item == null ? null : item.toString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isPrivilegedRole(String role) {
        if (role == null || role.isBlank()) {
            return false;
        }
        String normalized = role.trim().toUpperCase(Locale.ROOT);
        return "ADMIN".equals(normalized) || "DOCTOR".equals(normalized);
    }

    @PostMapping
    @Operation(summary = "Create advice")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<ApiResult<AdviceResponse>> createAdvice(@Valid @RequestBody AdviceRequest request) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.createAdvice(request)));
    }

    @GetMapping("/patient/{patientId}")
    @Operation(summary = "Query patient advices")
    public ResponseEntity<ApiResult<?>> getPatientAdvices(
            @PathVariable String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        try {
            Claims claims = extractClaims(request);
            boolean canQueryAnyPatient = isDoctorOrAdmin(claims);

            if (!canQueryAnyPatient) {
                String tokenPatientId = extractPatientId(request);
                if (tokenPatientId == null || !tokenPatientId.equals(patientId)) {
                    return ResponseEntity.status(HttpStatus.FORBIDDEN)
                            .body(ApiResult.failure(403, "Cannot view other patient's advices"));
                }
            }

            return ResponseEntity.ok(ApiResult.success(careWorkflowService.getPatientAdvices(patientId, page, size)));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to fetch advices: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error fetching advices", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResult.failure(500, "Internal server error"));
        }
    }

    @PostMapping("/{id}/ack")
    @Operation(summary = "Acknowledge advice")
    public ResponseEntity<ApiResult<AdviceResponse>> acknowledgeAdvice(@PathVariable String id) {
        return careWorkflowService.acknowledgeAdvice(id)
                .map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Advice not found")));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update advice")
    public ResponseEntity<ApiResult<AdviceResponse>> updateAdvice(
            @PathVariable String id,
            @Valid @RequestBody AdviceRequest request) {
        return careWorkflowService.updateAdvice(id, request)
                .map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Advice not found")));
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Complete advice")
    public ResponseEntity<ApiResult<AdviceResponse>> completeAdvice(@PathVariable String id) {
        return careWorkflowService.completeAdvice(id)
                .map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Advice not found")));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel advice")
    public ResponseEntity<ApiResult<AdviceResponse>> cancelAdvice(@PathVariable String id) {
        return careWorkflowService.cancelAdvice(id)
                .map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Advice not found")));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Query advice detail")
    public ResponseEntity<ApiResult<AdviceResponse>> getAdvice(@PathVariable String id) {
        return careWorkflowService.getAdvice(id)
                .map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Advice not found")));
    }

    @PostMapping("/internal")
    @Operation(summary = "Internal: Create advice from agent (no auth)")
    public ResponseEntity<ApiResult<AdviceResponse>> createAdviceInternal(@RequestBody Map<String, Object> payload) {
        try {
            String patientId = (String) payload.get("patientId");
            String requestId = (String) payload.get("requestId");
            String type = (String) payload.getOrDefault("type", "MEDICATION");
            String priority = (String) payload.getOrDefault("priority", "MEDIUM");
            String content = (String) payload.getOrDefault("content", "");

            AdviceRequest request = new AdviceRequest(
                patientId,
                requestId,
                AdviceRequest.AdviceType.valueOf(type.toUpperCase()),
                content,
                AdviceRequest.Priority.valueOf(priority.toUpperCase()),
                null
            );
            return ResponseEntity.ok(ApiResult.success(careWorkflowService.createAdvice(request)));
        } catch (Exception e) {
            logger.error("Error creating advice from agent", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResult.failure(500, "Failed to create advice: " + e.getMessage()));
        }
    }
}
