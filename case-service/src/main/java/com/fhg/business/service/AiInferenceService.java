package com.fhg.business.service;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;

public interface AiInferenceService {
    AnalyzeResponse analyze(AnalyzeRequest request);
}
