package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * Agent 诊断结果
 */
public class AgentResult {

    @SerializedName("requestId")
    private String requestId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("status")
    private String status;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("confidence")
    private Double confidence;

    @SerializedName("diagnosis")
    private String diagnosis;

    @SerializedName("explanation")
    private String explanation;

    @SerializedName("clinicalSignificance")
    private String clinicalSignificance;

    @SerializedName("recommendedAction")
    private String recommendedAction;

    @SerializedName("createdAt")
    private String createdAt;

    @SerializedName("completedAt")
    private String completedAt;

    public AgentResult() {
    }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getDiagnosis() { return diagnosis; }
    public void setDiagnosis(String diagnosis) { this.diagnosis = diagnosis; }

    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }

    public String getClinicalSignificance() { return clinicalSignificance; }
    public void setClinicalSignificance(String clinicalSignificance) { this.clinicalSignificance = clinicalSignificance; }

    public String getRecommendedAction() { return recommendedAction; }
    public void setRecommendedAction(String recommendedAction) { this.recommendedAction = recommendedAction; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public String getNormalizedRiskLevel() {
        return riskLevel != null ? riskLevel.toUpperCase() : "UNKNOWN";
    }

    public String getNormalizedStatus() {
        return status != null ? status.toUpperCase() : "PENDING";
    }
}
