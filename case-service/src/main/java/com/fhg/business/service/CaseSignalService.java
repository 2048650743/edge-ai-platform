package com.fhg.business.service;

import com.fhg.business.dto.ExplainResponse;
import com.fhg.business.dto.SignalResponse;
import com.fhg.business.entity.EcgCaseSignalEntity;

import java.util.List;
import java.util.Optional;

public interface CaseSignalService {
    void saveSignal(String requestId, String tenantId, int samplingRate, List<String> leadNames, List<List<Double>> signal);

    List<List<Double>> getSignal(String requestId);

    Optional<SignalResponse> getSignalResponse(String requestId);

    Optional<EcgCaseSignalEntity> getSignalEntity(String requestId);

    Optional<ExplainResponse> getExplainResponse(String requestId);
}
