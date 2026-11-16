package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 健康趋势数据点。
 * 字段与 case-service 的 /api/cases/trends/{patientId} 返回结构保持对齐。
 */
public class TrendPoint {

    @SerializedName("requestId")
    private String requestId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("riskScore")
    private Integer riskScore;

    @SerializedName("confidence")
    private Double confidence;

    @SerializedName("predictedLabel")
    private String predictedLabel;

    @SerializedName("predictedClass")
    private String predictedClass;

    @SerializedName("finalClass")
    private String finalClass;

    @SerializedName("finalLabel")
    private String finalLabel;

    @SerializedName("finalRiskLevel")
    private String finalRiskLevel;

    @SerializedName("modelVersion")
    private String modelVersion;

    @SerializedName("createdAt")
    private String createdAt;

    public TrendPoint() {
    }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Integer getRiskScore() { return riskScore; }
    public void setRiskScore(Integer riskScore) { this.riskScore = riskScore; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getPredictedLabel() { return predictedLabel; }
    public void setPredictedLabel(String predictedLabel) { this.predictedLabel = predictedLabel; }

    public String getPredictedClass() { return predictedClass; }
    public void setPredictedClass(String predictedClass) { this.predictedClass = predictedClass; }

    public String getFinalClass() { return finalClass; }
    public void setFinalClass(String finalClass) { this.finalClass = finalClass; }

    public String getFinalLabel() { return finalLabel; }
    public void setFinalLabel(String finalLabel) { this.finalLabel = finalLabel; }

    public String getFinalRiskLevel() { return finalRiskLevel; }
    public void setFinalRiskLevel(String finalRiskLevel) { this.finalRiskLevel = finalRiskLevel; }

    public String getModelVersion() { return modelVersion; }
    public void setModelVersion(String modelVersion) { this.modelVersion = modelVersion; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
