package com.fhgnet.patientapp.data.model;

import com.google.gson.annotations.SerializedName;

/**
 * 登录响应
 */
public class LoginResponse {

    @SerializedName("refreshToken")
    private String refreshToken;

    @SerializedName("token")
    private String token;

    @SerializedName("accessToken")
    private String accessToken;

    @SerializedName("username")
    private String username;

    @SerializedName("realName")
    private String realName;

    @SerializedName("role")
    private String role;

    @SerializedName("avatarUrl")
    private String avatarUrl;

    @SerializedName("tenantId")
    private String tenantId;

    @SerializedName("patientId")
    private String patientId;

    @SerializedName("gender")
    private String gender;

    @SerializedName("age")
    private Integer age;

    @SerializedName("phone")
    private String phone;

    @SerializedName("medicalHistory")
    private String medicalHistory;

    @SerializedName("roles")
    private java.util.List<String> roles;

    @SerializedName("permissions")
    private java.util.List<String> permissions;

    public LoginResponse() {
    }

    public String getToken() {
        return token != null ? token : accessToken;
    }
    public void setToken(String token) { this.token = token; }

    public String getRefreshToken() { return refreshToken; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }

    public String getUsername() { return username; }
    public String getRealName() { return realName; }
    public String getRole() { return role; }
    public String getAvatarUrl() { return avatarUrl; }
    public String getTenantId() { return tenantId; }
    public String getPatientId() { return patientId; }
    public String getGender() { return gender; }
    public Integer getAge() { return age; }
    public String getPhone() { return phone; }
    public String getMedicalHistory() { return medicalHistory; }
    public java.util.List<String> getRoles() { return roles; }
    public java.util.List<String> getPermissions() { return permissions; }
}
