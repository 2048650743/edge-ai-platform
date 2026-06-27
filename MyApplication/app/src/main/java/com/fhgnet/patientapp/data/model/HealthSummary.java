package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 健康统计概览
 */
public class HealthSummary {

    @SerializedName("totalRecords")
    private Integer totalRecords;

    @SerializedName("totalDiagnoses")
    private Integer totalDiagnoses;

    @SerializedName("pendingAdvices")
    private Integer pendingAdvices;

    @SerializedName("pendingFollowups")
    private Integer pendingFollowups;

    @SerializedName("latestCase")
    private Case latestCase;

    @SerializedName("latestDiagnosis")
    private DiagnosisRecord latestDiagnosis;

    @SerializedName("avgHeartRate")
    private Integer avgHeartRate;

    @SerializedName("latestHeartRate")
    private Integer latestHeartRate;

    public HealthSummary() {
    }

    public Integer getTotalRecords() {
        return totalRecords != null ? totalRecords : 0;
    }
    public void setTotalRecords(Integer totalRecords) { this.totalRecords = totalRecords; }

    public Integer getTotalDiagnoses() {
        return totalDiagnoses != null ? totalDiagnoses : totalRecords;
    }
    public void setTotalDiagnoses(Integer totalDiagnoses) { this.totalDiagnoses = totalDiagnoses; }

    public Integer getPendingAdvices() {
        return pendingAdvices != null ? pendingAdvices : 0;
    }
    public void setPendingAdvices(Integer pendingAdvices) { this.pendingAdvices = pendingAdvices; }

    public Integer getPendingFollowups() {
        return pendingFollowups != null ? pendingFollowups : 0;
    }
    public void setPendingFollowups(Integer pendingFollowups) { this.pendingFollowups = pendingFollowups; }

    public Case getLatestCase() { return latestCase; }
    public void setLatestCase(Case latestCase) { this.latestCase = latestCase; }

    public DiagnosisRecord getLatestDiagnosis() { return latestDiagnosis; }
    public void setLatestDiagnosis(DiagnosisRecord latestDiagnosis) { this.latestDiagnosis = latestDiagnosis; }

    public Integer getAvgHeartRate() {
        return avgHeartRate != null ? avgHeartRate : 0;
    }
    public void setAvgHeartRate(Integer avgHeartRate) { this.avgHeartRate = avgHeartRate; }

    public Integer getLatestHeartRate() {
        return latestHeartRate != null ? latestHeartRate : avgHeartRate;
    }
    public void setLatestHeartRate(Integer latestHeartRate) { this.latestHeartRate = latestHeartRate; }
}
