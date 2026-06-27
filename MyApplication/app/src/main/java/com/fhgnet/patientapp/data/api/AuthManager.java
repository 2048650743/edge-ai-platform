package com.fhgnet.patientapp.data.api;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.fhgnet.patientapp.data.model.User;
import com.google.gson.Gson;

/**
 * 认证管理：使用 SharedPreferences 持久化 token、refreshToken 与用户信息
 */
public class AuthManager {

    private static final String PREF_NAME = "patient_app_prefs";
    private static final String KEY_TOKEN = "auth_token";
    private static final String KEY_REFRESH_TOKEN = "refresh_token";
    private static final String KEY_USER = "user_info";
    private static final String KEY_BASE_URL = "base_url";

    public static final String DEFAULT_BASE_URL = "http://10.8.249.109:8080";

    private final SharedPreferences prefs;
    private final Gson gson;

    private String token;
    private String refreshToken;
    private User currentUser;

    public AuthManager(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        this.gson = new Gson();
        load();
    }

    private void load() {
        token = prefs.getString(KEY_TOKEN, null);
        refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null);
        String userJson = prefs.getString(KEY_USER, null);
        if (userJson != null) {
            try {
                currentUser = gson.fromJson(userJson, User.class);
            } catch (Exception e) {
                currentUser = null;
            }
        }
    }

    public void saveLogin(String token, String refreshToken, User user) {
        this.token = token;
        this.refreshToken = refreshToken;
        this.currentUser = user;
        SharedPreferences.Editor editor = prefs.edit();
        editor.putString(KEY_TOKEN, token);
        if (refreshToken != null) {
            editor.putString(KEY_REFRESH_TOKEN, refreshToken);
        }
        if (user != null) {
            editor.putString(KEY_USER, gson.toJson(user));
        }
        editor.apply();
    }

    /** 更新 token（refresh 后使用） */
    public void updateToken(String newToken) {
        this.token = newToken;
        prefs.edit().putString(KEY_TOKEN, newToken).apply();
    }

    public void updateUser(User user) {
        this.currentUser = user;
        SharedPreferences.Editor editor = prefs.edit();
        if (user != null) {
            editor.putString(KEY_USER, gson.toJson(user));
        } else {
            editor.remove(KEY_USER);
        }
        editor.apply();
    }

    public void logout() {
        token = null;
        refreshToken = null;
        currentUser = null;
        SharedPreferences.Editor editor = prefs.edit();
        editor.remove(KEY_TOKEN);
        editor.remove(KEY_REFRESH_TOKEN);
        editor.remove(KEY_USER);
        editor.apply();
    }

    public String getToken() {
        return token;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public boolean isLoggedIn() {
        return token != null && !token.isEmpty() && currentUser != null;
    }

    public String getPatientId() {
        if (currentUser != null && currentUser.getPatientId() != null) {
            return currentUser.getPatientId();
        }
        if (currentUser != null && currentUser.getId() != null) {
            return currentUser.getId();
        }
        return null;
    }

    public String getTenantId() {
        return currentUser != null ? currentUser.getTenantId() : null;
    }

    public String getBaseUrl() {
        return prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
    }

    public void setBaseUrl(String baseUrl) {
        prefs.edit().putString(KEY_BASE_URL, baseUrl).apply();
    }
}
