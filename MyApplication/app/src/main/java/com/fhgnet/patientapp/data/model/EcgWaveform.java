package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

import java.util.List;

/**
 * ECG 波形数据
 */
public class EcgWaveform {

    @SerializedName("requestId")
    private String requestId;

    @SerializedName("caseId")
    private String caseId;

    @SerializedName("sampleRate")
    private Integer samplingRate;

    @SerializedName("samplingRate")
    private Integer samplingRateAlt;

    @SerializedName("duration")
    private Double duration;

    @SerializedName("leadCount")
    private Integer leadCount;

    @SerializedName("data")
    private double[] data;

    @SerializedName("signal")
    private List<Double> signalList;

    @SerializedName("samples")
    private double[] samples;

    @SerializedName("minValue")
    private Double minValue;

    @SerializedName("maxValue")
    private Double maxValue;

    public EcgWaveform() {
    }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }

    public String getCaseId() { return caseId; }
    public void setCaseId(String caseId) { this.caseId = caseId; }

    public int getSampleRate() {
        if (samplingRate != null) return samplingRate;
        if (samplingRateAlt != null) return samplingRateAlt;
        return 250;
    }
    public void setSampleRate(Integer sampleRate) { this.samplingRate = sampleRate; }

    public double getDuration() {
        return duration != null ? duration : 0;
    }
    public void setDuration(Double duration) { this.duration = duration; }

    public int getLeadCount() {
        return leadCount != null ? leadCount : 1;
    }
    public void setLeadCount(Integer leadCount) { this.leadCount = leadCount; }

    public double[] getData() {
        if (data != null) return data;
        if (signalList != null && !signalList.isEmpty()) {
            double[] arr = new double[signalList.size()];
            for (int i = 0; i < signalList.size(); i++) {
                arr[i] = signalList.get(i) != null ? signalList.get(i) : 0.0;
            }
            return arr;
        }
        return samples;
    }
    public void setData(double[] data) { this.data = data; }

    public double[] getSamples() { return samples; }
    public void setSamples(double[] samples) { this.samples = samples; }

    public Double getMinValue() { return minValue; }
    public void setMinValue(Double minValue) { this.minValue = minValue; }

    public Double getMaxValue() { return maxValue; }
    public void setMaxValue(Double maxValue) { this.maxValue = maxValue; }
}
