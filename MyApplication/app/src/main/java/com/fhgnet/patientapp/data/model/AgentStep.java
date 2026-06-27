package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * Agent 诊断步骤
 */
public class AgentStep {

    @SerializedName("step")
    private String step;

    @SerializedName("name")
    private String name;

    @SerializedName("status")
    private String status;

    @SerializedName("message")
    private String message;

    @SerializedName("content")
    private String content;

    @SerializedName("timestamp")
    private String timestamp;

    @SerializedName("duration")
    private Double duration;

    public AgentStep() {
    }

    public AgentStep(String step, String name, String status) {
        this.step = step;
        this.name = name;
        this.status = status;
    }

    public String getStep() { return step; }
    public void setStep(String step) { this.step = step; }

    public String getName() {
        return name != null ? name : step;
    }
    public void setName(String name) { this.name = name; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public String getContent() {
        return content != null ? content : message;
    }
    public void setContent(String content) { this.content = content; }

    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }

    public Double getDuration() { return duration; }
    public void setDuration(Double duration) { this.duration = duration; }

    public String getNormalizedStatus() {
        return status != null ? status.toUpperCase() : "PENDING";
    }
}
