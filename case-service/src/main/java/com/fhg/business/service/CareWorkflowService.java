package com.fhg.business.service;

import com.fhg.business.dto.AdviceRequest;
import com.fhg.business.dto.AdviceResponse;
import com.fhg.business.dto.FeedbackRequest;
import com.fhg.business.dto.FollowupRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface CareWorkflowService {

    AdviceResponse createAdvice(AdviceRequest request);

    List<AdviceResponse> getPatientAdvices(String patientId, int page, int size);

    Optional<AdviceResponse> getAdvice(String id);

    Optional<AdviceResponse> acknowledgeAdvice(String id);

    Optional<AdviceResponse> completeAdvice(String id);

    Optional<AdviceResponse> cancelAdvice(String id);

    Optional<AdviceResponse> updateAdvice(String id, AdviceRequest request);

    Map<String, Object> submitFeedback(FeedbackRequest request);

    List<Map<String, Object>> getFeedbackByAdvice(String adviceId);

    List<Map<String, Object>> getFeedbackByCase(String caseId);

    Map<String, Object> createFollowup(FollowupRequest request);

    Optional<Map<String, Object>> updateFollowup(String id, FollowupRequest request);

    List<Map<String, Object>> getPatientFollowups(String patientId, int page, int size);

    Optional<Map<String, Object>> completeFollowup(String id, String reason);

    Optional<Map<String, Object>> cancelFollowup(String id);

    List<Map<String, Object>> getWorklist(String status, String riskLevel, int page, int size);

    List<Map<String, Object>> getPatientFeedbackSummary(String patientId);

    Map<String, Object> getDeviceMetrics(String deviceId);

    Map<String, Object> batchProcessAdvice(Map<String, Object> request);
}
