package com.fhg.business.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhg.business.dto.ExplainResponse;
import com.fhg.business.dto.ExplainWindow;
import com.fhg.business.dto.SignalResponse;
import com.fhg.business.entity.EcgCaseSignalEntity;
import com.fhg.business.entity.EcgSignalDocument;
import com.fhg.business.mapper.EcgCaseSignalMapper;
import com.fhg.business.mapper.EcgSignalMongoRepository;
import com.fhg.business.security.TenantContext;
import com.fhg.business.service.CaseSignalService;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class CaseSignalServiceImpl implements CaseSignalService {

    private final EcgCaseSignalMapper signalMapper;
    private final EcgSignalMongoRepository mongoRepository;
    private final ObjectMapper objectMapper;

    public CaseSignalServiceImpl(EcgCaseSignalMapper signalMapper,
                                 EcgSignalMongoRepository mongoRepository,
                                 ObjectMapper objectMapper) {
        this.signalMapper = signalMapper;
        this.mongoRepository = mongoRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public void saveSignal(String requestId, String tenantId, int samplingRate,
                           List<String> leadNames, List<List<Double>> signal) {
        if (samplingRate <= 0 || samplingRate > 10000) {
            throw new IllegalArgumentException(
                    "Sampling rate must be between 1 and 10000 Hz, got: " + samplingRate);
        }
        
        List<String> finalLeadNames = leadNames != null && !leadNames.isEmpty() 
            ? leadNames 
            : generateDefaultLeadNames(signal);
        
        String signalData;
        try {
            signalData = objectMapper.writeValueAsString(signal);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Signal serialization failed", e);
        }

        Optional<EcgSignalDocument> existingDoc = mongoRepository.findByRequestId(requestId);
        EcgSignalDocument mongoDoc;
        if (existingDoc.isPresent()) {
            mongoDoc = existingDoc.get();
            mongoDoc.setSamplingRate(samplingRate);
            mongoDoc.setLeadNames(String.join(",", finalLeadNames));
            mongoDoc.setSignalData(signalData);
        } else {
            mongoDoc = new EcgSignalDocument(requestId, tenantId, samplingRate,
                    String.join(",", finalLeadNames), signalData);
        }
        mongoDoc = mongoRepository.save(mongoDoc);

        EcgCaseSignalEntity existed = isGlobalTenant(tenantId)
                ? signalMapper.selectByRequestId(requestId)
                : signalMapper.selectByRequestIdAndTenant(requestId, tenantId);
        EcgCaseSignalEntity entity = existed == null ? new EcgCaseSignalEntity() : existed;
        entity.setRequestId(requestId);
        entity.setTenantId(tenantId);
        entity.setSamplingRate(samplingRate);
        entity.setLeadNames(String.join(",", finalLeadNames));
        entity.setMongoId(mongoDoc.getId());
        entity.setCreatedAt(entity.getCreatedAt() == null ? OffsetDateTime.now(ZoneOffset.UTC) : entity.getCreatedAt());

        if (entity.getId() == null) {
            signalMapper.insert(entity);
        } else {
            signalMapper.updateById(entity);
        }
    }

    @Override
    public List<List<Double>> getSignal(String requestId) {
        Optional<EcgSignalDocument> doc = mongoRepository.findByRequestId(requestId);
        if (doc.isEmpty()) {
            throw new IllegalStateException("ECG signal not found: " + requestId);
        }

        try {
            return objectMapper.readValue(
                    doc.get().getSignalData(),
                    objectMapper.getTypeFactory().constructCollectionType(
                            List.class,
                            objectMapper.getTypeFactory().constructCollectionType(List.class, Double.class)
                    )
            );
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Signal deserialization failed", e);
        }
    }

    @Override
    public Optional<SignalResponse> getSignalResponse(String requestId) {
        String tenantId = resolveTenantId();
        EcgCaseSignalEntity signalEntity = isGlobalTenant(tenantId)
                ? signalMapper.selectByRequestId(requestId)
                : signalMapper.selectByRequestIdAndTenant(requestId, tenantId);
        Optional<EcgSignalDocument> doc = mongoRepository.findByRequestId(requestId);
        if (signalEntity == null && doc.isEmpty()) {
            return Optional.empty();
        }

        if (signalEntity != null) {
            List<Double> lead0 = doc.map(this::decodeLead0).orElseGet(List::of);
            List<String> leadNames = parseLeadNames(signalEntity.getLeadNames());
            return Optional.of(new SignalResponse(signalEntity.getRequestId(), signalEntity.getSamplingRate(), leadNames, lead0));
        }

        EcgSignalDocument signalDoc = doc.get();
        List<Double> lead0 = decodeLead0(signalDoc);
        List<String> leadNames = parseLeadNames(signalDoc.getLeadNames());
        return Optional.of(new SignalResponse(requestId, signalDoc.getSamplingRate(), leadNames, lead0));
    }

    @Override
    public Optional<EcgCaseSignalEntity> getSignalEntity(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return Optional.empty();
        }
        String tenantId = resolveTenantId();
        EcgCaseSignalEntity signalEntity = isGlobalTenant(tenantId)
                ? signalMapper.selectByRequestId(requestId)
                : signalMapper.selectByRequestIdAndTenant(requestId, tenantId);
        return Optional.ofNullable(signalEntity);
    }

    @Override
    public Optional<ExplainResponse> getExplainResponse(String requestId) {
        Optional<SignalResponse> signalOpt = getSignalResponse(requestId);
        if (signalOpt.isEmpty()) {
            return Optional.empty();
        }
        List<ExplainWindow> windows = computeExplainWindows(signalOpt.get().signal(), 120, 60);
        return Optional.of(new ExplainResponse(requestId, windows));
    }

    private List<String> generateDefaultLeadNames(List<List<Double>> signal) {
        int channelCount = 1;
        if (signal != null && !signal.isEmpty()) {
            channelCount = signal.get(0).size();
        }
        List<String> defaultNames = new java.util.ArrayList<>();
        for (int i = 0; i < channelCount; i++) {
            defaultNames.add("ECG-" + i);
        }
        return defaultNames;
    }

    private List<String> parseLeadNames(String rawLeadNames) {
        if (rawLeadNames == null || rawLeadNames.isBlank()) {
            return List.of("II");
        }
        return List.of(rawLeadNames.split(","));
    }

    private List<Double> decodeLead0(EcgSignalDocument doc) {
        if (doc == null || doc.getSignalData() == null || doc.getSignalData().isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(doc.getSignalData());
            if (!root.isArray() || root.isEmpty()) {
                return List.of();
            }
            JsonNode first = root.get(0);
            if (first != null && first.isArray()) {
                List<Double> lead0 = new ArrayList<>();
                for (JsonNode sampleNode : root) {
                    if (sampleNode.isArray() && !sampleNode.isEmpty() && sampleNode.get(0).isNumber()) {
                        lead0.add(sampleNode.get(0).asDouble());
                    }
                }
                return lead0;
            }
            List<Double> single = new ArrayList<>();
            for (JsonNode node : root) {
                if (node.isNumber()) {
                    single.add(node.asDouble());
                }
            }
            return single;
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<ExplainWindow> computeExplainWindows(List<Double> signal, int windowSize, int step) {
        if (signal == null || signal.size() < windowSize) {
            return List.of();
        }
        List<ExplainWindow> windows = new ArrayList<>();
        for (int i = 0; i + windowSize <= signal.size(); i += step) {
            double mean = 0.0;
            for (int j = i; j < i + windowSize; j++) {
                mean += signal.get(j);
            }
            mean /= windowSize;

            double variance = 0.0;
            for (int j = i; j < i + windowSize; j++) {
                double diff = signal.get(j) - mean;
                variance += diff * diff;
            }
            variance /= windowSize;
            windows.add(new ExplainWindow(i, i + windowSize, variance));
        }
        return windows;
    }

    private String resolveTenantId() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? "DEFAULT" : tenantId;
    }

    private boolean isGlobalTenant(String tenantId) {
        return "GLOBAL".equalsIgnoreCase(tenantId);
    }
}
