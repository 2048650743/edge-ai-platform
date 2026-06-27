package com.fhg.business.client;

import com.fhg.business.dto.UserInfoResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class AuthServiceFallbackFactory implements FallbackFactory<AuthServiceClient> {

    private static final Logger logger = LoggerFactory.getLogger(AuthServiceFallbackFactory.class);

    @Override
    public AuthServiceClient create(Throwable cause) {
        logger.error("Auth service fallback triggered: {}", cause.getMessage());
        return new AuthServiceClient() {
            @Override
            public UserInfoResponse getUserByUsername(String username) {
                logger.warn("Auth service unavailable, returning null for username={}", username);
                return null;
            }

            @Override
            public UserInfoResponse getUserById(Long userId) {
                logger.warn("Auth service unavailable, returning null for userId={}", userId);
                return null;
            }

            @Override
            public UserInfoResponse getUserByPatientId(String patientId) {
                logger.warn("Auth service unavailable, returning null for patientId={}", patientId);
                return null;
            }

            @Override
            public Map<String, Boolean> userExists(Long userId) {
                logger.warn("Auth service unavailable, assuming user exists for userId={}", userId);
                return Map.of("exists", true);
            }

            @Override
            public Map<String, Object> resolvePatient(Map<String, String> body) {
                String realName = body.getOrDefault("realName", "unknown");
                logger.warn("Auth service unavailable, returning raw name as patientId for realName={}", realName);
                return Map.of("patientId", realName, "username", realName, "realName", realName, "isNew", false);
            }
        };
    }
}
