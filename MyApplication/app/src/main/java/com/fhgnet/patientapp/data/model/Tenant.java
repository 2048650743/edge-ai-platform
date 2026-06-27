package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 医疗机构
 */
public class Tenant {

    @SerializedName(value="tenantId", alternate={"id"})
    private String id;

    @SerializedName(value="tenantName", alternate={"name"})
    private String name;

    @SerializedName("code")
    private String code;

    @SerializedName("description")
    private String description;

    public Tenant() {
    }

    public Tenant(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @Override
    public String toString() {
        return name != null ? name : id;
    }
}
