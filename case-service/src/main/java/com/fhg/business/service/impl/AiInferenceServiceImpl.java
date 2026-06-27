package com.fhg.business.service.impl;

import com.fhg.business.client.AiInferenceClient;
import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import com.fhg.business.service.AiInferenceService;
import org.springframework.stereotype.Service;

@Service
public class AiInferenceServiceImpl implements AiInferenceService {

    private final AiInferenceClient aiInferenceClient;

    public AiInferenceServiceImpl(AiInferenceClient aiInferenceClient) {
        this.aiInferenceClient = aiInferenceClient;
    }

    @Override
    public AnalyzeResponse analyze(AnalyzeRequest request) {
        return aiInferenceClient.analyze(request);
    }
}
