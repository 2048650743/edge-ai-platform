package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 健康趋势数据点
 */
public class TrendPoint {

    @SerializedName("date")
    private String date;

    @SerializedName("heartRate")
    private Integer heartRate;

    @SerializedName("avgHeartRate")
    private Integer avgHeartRate;

    @SerializedName("maxHeartRate")
    private Integer maxHeartRate;

    @SerializedName("minHeartRate")
    private Integer minHeartRate;

    @SerializedName("riskLevel")
    private String riskLevel;

    @SerializedName("caseCount")
    private Integer caseCount;

    public TrendPoint() {
    }

    public TrendPoint(String date, int heartRate) {
        this.date = date;
        this.heartRate = heartRate;
    }

    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public Integer getHeartRate() {
        return heartRate != null ? heartRate : avgHeartRate;
    }
    public void setHeartRate(Integer heartRate) { this.heartRate = heartRate; }

    public Integer getAvgHeartRate() { return avgHeartRate; }
    public void setAvgHeartRate(Integer avgHeartRate) { this.avgHeartRate = avgHeartRate; }

    public Integer getMaxHeartRate() { return maxHeartRate; }
    public void setMaxHeartRate(Integer maxHeartRate) { this.maxHeartRate = maxHeartRate; }

    public Integer getMinHeartRate() { return minHeartRate; }
    public void setMinHeartRate(Integer minHeartRate) { this.minHeartRate = minHeartRate; }

    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }

    public Integer getCaseCount() { return caseCount != null ? caseCount : 0; }
    public void setCaseCount(Integer caseCount) { this.caseCount = caseCount; }
}
