package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 随访计划
 */
public class FollowupPlan {

    @SerializedName("id")
    private String id;

    @SerializedName("followupId")
    private String followupId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("title")
    private String title;

    @SerializedName("description")
    private String description;

    @SerializedName("scheduledAt")
    private String scheduledAt;

    @SerializedName("scheduledDate")
    private String scheduledDate;

    @SerializedName("status")
    private String status;

    @SerializedName("type")
    private String type;

    @SerializedName("createdAt")
    private String createdAt;

    @SerializedName("completedAt")
    private String completedAt;

    public FollowupPlan() {
    }

    public String getId() {
        return id != null ? id : followupId;
    }
    public void setId(String id) { this.id = id; }

    public String getFollowupId() { return followupId; }
    public void setFollowupId(String followupId) { this.followupId = followupId; }

    public String getPatientId() { return patientId; }
    public void setPatientId(String patientId) { this.patientId = patientId; }

    public String getTitle() { return title != null ? title : "随访计划"; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(String scheduledAt) { this.scheduledAt = scheduledAt; }

    public String getScheduledDate() {
        return scheduledDate != null ? scheduledDate : scheduledAt;
    }
    public void setScheduledDate(String scheduledDate) { this.scheduledDate = scheduledDate; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getType() { return type != null ? type : "followup"; }
    public void setType(String type) { this.type = type; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public String getNormalizedStatus() {
        return status != null ? status.toUpperCase() : "SCHEDULED";
    }
}
