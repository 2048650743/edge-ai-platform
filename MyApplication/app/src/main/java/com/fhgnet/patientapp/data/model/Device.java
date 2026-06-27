package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 设备
 */
public class Device {

    @SerializedName("id")
    private String id;

    @SerializedName("deviceId")
    private String deviceId;

    @SerializedName("name")
    private String name;

    @SerializedName("model")
    private String model;

    @SerializedName("type")
    private String type;

    @SerializedName("status")
    private String status;

    @SerializedName("lastOnlineAt")
    private String lastOnlineAt;

    @SerializedName("boundAt")
    private String boundAt;

    @SerializedName("createdAt")
    private String createdAt;

    @SerializedName("alias")
    private String alias;

    @SerializedName("battery")
    private Integer battery;

    public Device() {
    }

    public Device(String id, String name, String status) {
        this.id = id;
        this.deviceId = id;
        this.name = name;
        this.status = status;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getDeviceId() { return deviceId != null ? deviceId : id; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getName() {
        if (name != null && !name.isEmpty()) return name;
        if (alias != null && !alias.isEmpty()) return alias;
        if (deviceId != null && !deviceId.isEmpty()) return deviceId;
        return id;
    }
    public void setName(String name) { this.name = name; }

    public String getModel() { return model != null ? model : "ECG Device"; }
    public void setModel(String model) { this.model = model; }

    public String getType() { return type != null ? type : "ECG"; }
    public void setType(String type) { this.type = type; }

    public String getStatus() { return status != null ? status : "online"; }
    public void setStatus(String status) { this.status = status; }

    public String getLastOnlineAt() { return lastOnlineAt; }
    public void setLastOnlineAt(String lastOnlineAt) { this.lastOnlineAt = lastOnlineAt; }

    public String getBoundAt() { return boundAt; }
    public void setBoundAt(String boundAt) { this.boundAt = boundAt; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getAlias() { return alias; }
    public void setAlias(String alias) { this.alias = alias; }

    public Integer getBattery() { return battery; }
    public void setBattery(Integer battery) { this.battery = battery; }
}
