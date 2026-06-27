package com.fhg.business.client;

import com.fhg.business.dto.AnalyzeRequest;
import com.fhg.business.dto.AnalyzeResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

@Component
public class AiInferenceFallbackFactory implements FallbackFactory<AiInferenceClient> {

    private static final Logger logger = LoggerFactory.getLogger(AiInferenceFallbackFactory.class);

    @Override
    public AiInferenceClient create(Throwable cause) {
        logger.error("AI Inference service fallback triggered: {}", cause.getMessage());
        return request -> {
            logger.warn("Returning degraded response for requestId={}, patientId={}",
                    request.requestId(), request.patientId());
            return new AnalyzeResponse(
                    request.requestId(),
                    "DEGRADED",
                    "SERVICE_UNAVAILABLE",
                    0.0,
                    true,
                    "UNKNOWN",
                    0,
                    "fallback",
                    OffsetDateTime.now()
            );
        };
    }
}
