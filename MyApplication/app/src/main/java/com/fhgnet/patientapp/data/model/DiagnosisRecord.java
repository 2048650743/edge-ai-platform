package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 诊断记录
 */
public class DiagnosisRecord {

    @SerializedName("requestId")
    private String requestId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("diagnosisStage")
    private String diagnosisStage;

    @SerializedName("timestamp")
    private String timestamp;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("confidence")
    private Double confidence;

    @SerializedName("predictedClass")
    private String predictedClass;

    @SerializedName("predictedLabel")
    private String predictedLabel;

    @SerializedName("finalClass")
    private String finalClass;

    @SerializedName("finalLabel")
    private String finalLabel;

    @SerializedName("finalRiskLevel")
    private String finalRiskLevel;

    @SerializedName("rejected")
    private Boolean rejected;

    @SerializedName("doctorComment")
    private String doctorComment;

    @SerializedName("recommendedAction")
    private String recommendedAction;

    @SerializedName("doctorName")
    private String doctorName;

    public DiagnosisRecord() {
    }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getDiagnosisStage() { return diagnosisStage != null ? diagnosisStage : "AI"; }
    public void setDiagnosisStage(String diagnosisStage) { this.diagnosisStage = diagnosisStage; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Double getConfidence() { return confidence; }
    public void setConfidence(Double confidence) { this.confidence = confidence; }

    public String getPredictedClass() { return predictedClass; }
    public void setPredictedClass(String predictedClass) { this.predictedClass = predictedClass; }

    public String getPredictedLabel() { return predictedLabel; }
    public void setPredictedLabel(String predictedLabel) { this.predictedLabel = predictedLabel; }

    public String getFinalClass() { return finalClass; }
    public void setFinalClass(String finalClass) { this.finalClass = finalClass; }

    public String getFinalLabel() { return finalLabel; }
    public void setFinalLabel(String finalLabel) { this.finalLabel = finalLabel; }

    public String getFinalRiskLevel() { return finalRiskLevel; }
    public void setFinalRiskLevel(String finalRiskLevel) { this.finalRiskLevel = finalRiskLevel; }

    /** 获取最终诊断分类（优先使用医生纠正后的结果） */
    public String getDisplayClass() {
        return finalClass != null && !finalClass.isEmpty() ? finalClass : predictedClass;
    }

    /** 获取最终诊断标签（优先使用医生纠正后的结果） */
    public String getDisplayLabel() {
        return finalLabel != null && !finalLabel.isEmpty() ? finalLabel : predictedLabel;
    }

    /** 获取最终风险等级（优先使用医生纠正后的结果） */
    public String getDisplayRiskLevel() {
        return finalRiskLevel != null && !finalRiskLevel.isEmpty() ? finalRiskLevel : riskLevel;
    }

    /** 是否被医生纠正过 */
    public boolean isCorrected() {
        return finalClass != null && !finalClass.isEmpty() && !finalClass.equals(predictedClass);
    }

    public Boolean getRejected() { return rejected != null ? rejected : false; }
    public void setRejected(Boolean rejected) { this.rejected = rejected; }

    public String getDoctorComment() { return doctorComment; }
    public void setDoctorComment(String doctorComment) { this.doctorComment = doctorComment; }

    public String getRecommendedAction() { return recommendedAction; }
    public void setRecommendedAction(String recommendedAction) { this.recommendedAction = recommendedAction; }

    public String getDoctorName() { return doctorName; }
    public void setDoctorName(String doctorName) { this.doctorName = doctorName; }

    public String getNormalizedRiskLevel() {
        return riskLevel != null ? riskLevel.toUpperCase() : "UNKNOWN";
    }
}
