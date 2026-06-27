package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 设备数据记录
 */
public class DeviceData {

    @SerializedName("id")
    private String id;

    @SerializedName("deviceId")
    private String deviceId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("caseId")
    private String caseId;

    @SerializedName("collectedAt")
    private String collectedAt;

    @SerializedName("status")
    private String status;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("summary")
    private String summary;

    @SerializedName("duration")
    private Integer duration;

    public DeviceData() {
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getCaseId() { return caseId; }
    public void setCaseId(String caseId) { this.caseId = caseId; }

    public String getCollectedAt() { return collectedAt; }
    public void setCollectedAt(String collectedAt) { this.collectedAt = collectedAt; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }

    public Integer getDuration() { return duration; }
    public void setDuration(Integer duration) { this.duration = duration; }

    public String getNormalizedRiskLevel() {
        return riskLevel != null ? riskLevel.toUpperCase() : "UNKNOWN";
    }
}
