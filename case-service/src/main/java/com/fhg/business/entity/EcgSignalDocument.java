package com.fhg.business.entity;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.OffsetDateTime;

@Data
@Document(collection = "ecg_signals")
public class EcgSignalDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String requestId;

    @Indexed
    private String tenantId;

    private Integer samplingRate;

    private String leadNames;

    private String signalData;

    private OffsetDateTime createdAt;

    public EcgSignalDocument() {
        this.createdAt = OffsetDateTime.now();
    }

    public EcgSignalDocument(String requestId, String tenantId, Integer samplingRate, 
                            String leadNames, String signalData) {
        this.requestId = requestId;
        this.tenantId = tenantId;
        this.samplingRate = samplingRate;
        this.leadNames = leadNames;
        this.signalData = signalData;
        this.createdAt = OffsetDateTime.now();
    }
}