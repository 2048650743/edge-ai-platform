package com.fhg.business.client;

import com.fhg.business.dto.UserInfoResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

@FeignClient(
        name = "auth-service",
        url = "${auth.service.url:http://auth-service:8082}",
        fallbackFactory = AuthServiceFallbackFactory.class
)
public interface AuthServiceClient {

    @GetMapping("/api/auth/users/username/{username}")
    UserInfoResponse getUserByUsername(@PathVariable String username);

    @GetMapping("/api/auth/users/id/{userId}")
    UserInfoResponse getUserById(@PathVariable Long userId);

    @GetMapping("/api/auth/users/patient/{patientId}")
    UserInfoResponse getUserByPatientId(@PathVariable String patientId);

    @GetMapping("/api/auth/users/exists/{userId}")
    Map<String, Boolean> userExists(@PathVariable Long userId);

    @PostMapping("/api/auth/resolve-patient")
    Map<String, Object> resolvePatient(@RequestBody Map<String, String> body);
}
