package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 病例/采集记录
 */
public class Case {

    @SerializedName("id")
    private String id;

    @SerializedName("requestId")
    private String requestId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("deviceId")
    private String deviceId;

    @SerializedName("collectedAt")
    private String collectedAt;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("confidence")
    private double confidence;

    @SerializedName("status")
    private String status;

    @SerializedName("summary")
    private String summary;

    @SerializedName("predictedLabel")
    private String predictedLabel;

    @SerializedName("finalClass")
    private String finalClass;

    @SerializedName("finalLabel")
    private String finalLabel;

    @SerializedName("finalRiskLevel")
    private String finalRiskLevel;

    @SerializedName("createdAt")
    private String createdAt;

    @SerializedName("updatedAt")
    private String updatedAt;

    @SerializedName("analyzedAt")
    private String analyzedAt;

    @SerializedName("reviewedAt")
    private String reviewedAt;

    @SerializedName("diagnosis")
    private String diagnosis;

    @SerializedName("notes")
    private String notes;

    public Case() {
    }

    public String getId() {
        return id != null ? id : requestId;
    }
    public void setId(String id) { this.id = id; }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getCollectedAt() { return collectedAt; }
    public void setCollectedAt(String collectedAt) { this.collectedAt = collectedAt; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public String getPredictedLabel() { return predictedLabel; }
    public void setPredictedLabel(String predictedLabel) { this.predictedLabel = predictedLabel; }

    public String getFinalClass() { return finalClass; }
    public void setFinalClass(String finalClass) { this.finalClass = finalClass; }

    public String getFinalLabel() { return finalLabel; }
    public void setFinalLabel(String finalLabel) { this.finalLabel = finalLabel; }

    public String getFinalRiskLevel() { return finalRiskLevel; }
    public void setFinalRiskLevel(String finalRiskLevel) { this.finalRiskLevel = finalRiskLevel; }

    /** 获取最终诊断标签（优先使用医生纠正后的结果） */
    public String getDisplayLabel() {
        return finalLabel != null && !finalLabel.isEmpty() ? finalLabel : predictedLabel;
    }

    /** 获取最终风险等级（优先使用医生纠正后的结果） */
    public String getDisplayRiskLevel() {
        return finalRiskLevel != null && !finalRiskLevel.isEmpty() ? finalRiskLevel : riskLevel;
    }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    public String getAnalyzedAt() {
        return analyzedAt != null ? analyzedAt : updatedAt;
    }
    public void setAnalyzedAt(String analyzedAt) { this.analyzedAt = analyzedAt; }

    public String getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(String reviewedAt) { this.reviewedAt = reviewedAt; }

    public String getDiagnosis() { return diagnosis; }
    public void setDiagnosis(String diagnosis) { this.diagnosis = diagnosis; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    /** 风险等级标准化为大写 */
    public String getNormalizedRiskLevel() {
        return riskLevel != null ? riskLevel.toUpperCase() : "UNKNOWN";
    }
}
