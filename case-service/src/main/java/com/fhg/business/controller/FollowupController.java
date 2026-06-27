package com.fhg.business.controller;

import com.fhg.business.dto.FollowupRequest;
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
@RequestMapping("/api/followups")
@Tag(name = "Followup", description = "Closed-loop followup API")
public class FollowupController {

    private static final Logger logger = LoggerFactory.getLogger(FollowupController.class);

    private final CareWorkflowService careWorkflowService;
    private final JwtUtils jwtUtils;

    public FollowupController(CareWorkflowService careWorkflowService, JwtUtils jwtUtils) {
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
    @Operation(summary = "Create followup")
    public ResponseEntity<ApiResult<?>> createFollowup(@Valid @RequestBody FollowupRequest request) {
        return ResponseEntity.ok(ApiResult.success(careWorkflowService.createFollowup(request)));
    }

    @GetMapping("/patient/{patientId}")
    @Operation(summary = "Query patient followups")
    public ResponseEntity<ApiResult<?>> getPatientFollowups(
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
                            .body(ApiResult.failure(403, "Cannot view other patient's followups"));
                }
            }

            return ResponseEntity.ok(ApiResult.success(careWorkflowService.getPatientFollowups(patientId, page, size)));
        } catch (IllegalArgumentException e) {
            logger.warn("Failed to fetch followups: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResult.failure(401, e.getMessage()));
        } catch (Exception e) {
            logger.error("Error fetching followups", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResult.failure(500, "Internal server error"));
        }
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update followup")
    public ResponseEntity<ApiResult<?>> updateFollowup(@PathVariable String id, @Valid @RequestBody FollowupRequest request) {
        return careWorkflowService.updateFollowup(id, request)
                .<ResponseEntity<ApiResult<?>>>map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Followup not found")));
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Complete followup")
    public ResponseEntity<ApiResult<?>> completeFollowup(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : null;
        return careWorkflowService.completeFollowup(id, reason)
                .<ResponseEntity<ApiResult<?>>>map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Followup not found")));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel followup")
    public ResponseEntity<ApiResult<?>> cancelFollowup(@PathVariable String id) {
        return careWorkflowService.cancelFollowup(id)
                .<ResponseEntity<ApiResult<?>>>map(item -> ResponseEntity.ok(ApiResult.success(item)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResult.failure(404, "Followup not found")));
    }

    @PostMapping("/internal")
    @Operation(summary = "Internal: Create followup from agent (no auth)")
    public ResponseEntity<ApiResult<?>> createFollowupInternal(@RequestBody Map<String, Object> payload) {
        try {
            String patientId = (String) payload.get("patientId");
            String requestId = (String) payload.get("requestId");
            String title = (String) payload.getOrDefault("title", "AI 随访计划");
            String description = (String) payload.get("description");
            String scheduledAt = (String) payload.get("scheduledAt");

            if (scheduledAt == null || scheduledAt.isBlank()) {
                scheduledAt = java.time.OffsetDateTime.now().plusMonths(1).toString();
            }

            FollowupRequest request = new FollowupRequest(patientId, title, description, scheduledAt, requestId);
            return ResponseEntity.ok(ApiResult.success(careWorkflowService.createFollowup(request)));
        } catch (Exception e) {
            logger.error("Error creating followup from agent", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResult.failure(500, "Failed to create followup: " + e.getMessage()));
        }
    }
}
