package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 注册请求
 */
public class RegisterRequest {

    @SerializedName("username")
    private String username;

    @SerializedName("password")
    private String password;

    @SerializedName("name")
    private String name;

    @SerializedName("realName")
    private String realName;

    @SerializedName("phone")
    private String phone;

    @SerializedName("email")
    private String email;

    @SerializedName("tenantId")
    private String tenantId;

    @SerializedName("organization")
    private String organization;

    public RegisterRequest() {
    }

    public RegisterRequest(String username, String password, String name, String tenantId) {
        this.username = username;
        this.password = password;
        this.name = name;
        this.realName = name;
        this.tenantId = tenantId;
        this.organization = tenantId;
    }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getRealName() { return realName; }
    public void setRealName(String realName) { this.realName = realName; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getOrganization() { return organization; }
    public void setOrganization(String organization) { this.organization = organization; }
}
