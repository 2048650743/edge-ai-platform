package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 医生建议
 */
public class Advice {

    @SerializedName("id")
    private String id;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("caseId")
    private String caseId;

    @SerializedName("type")
    private String type;

    @SerializedName("content")
    private String content;

    @SerializedName("priority")
    private String priority;

    @SerializedName("validUntil")
    private String validUntil;

    @SerializedName("status")
    private String status;

    @SerializedName("createdAt")
    private String createdAt;

    @SerializedName("acknowledgedAt")
    private String acknowledgedAt;

    @SerializedName("completedAt")
    private String completedAt;

    public Advice() {
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getCaseId() { return caseId; }
    public void setCaseId(String caseId) { this.caseId = caseId; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }

    public String getValidUntil() { return validUntil; }
    public void setValidUntil(String validUntil) { this.validUntil = validUntil; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(String acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public String getNormalizedStatus() {
        return status != null ? status.toUpperCase() : "PENDING";
    }

    public String getNormalizedPriority() {
        return priority != null ? priority.toUpperCase() : "LOW";
    }
}
