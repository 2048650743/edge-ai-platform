package com.fhg.business.client;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(
        name = "ai-inference-client",
        url = "${ai.base-url}",
        fallbackFactory = AiInferenceFallbackFactory.class
)
public interface AiInferenceClient {
    @PostMapping("/v1/inference/ecg")
    AnalyzeResponse analyze(@RequestBody AnalyzeRequest request);
}
