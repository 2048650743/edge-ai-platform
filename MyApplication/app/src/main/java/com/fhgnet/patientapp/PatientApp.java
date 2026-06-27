package com.fhgnet.patientapp;

import android.app.Application;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.api.AuthManager;
import com.fhgnet.patientapp.util.AvatarUtils;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;

/**
 * Application 入口
 */
public class PatientApp extends Application {

    private static PatientApp instance;

    private Gson gson;
    private OkHttpClient httpClient;
    private ApiService apiService;
    private AuthManager authManager;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        // 初始化 Gson
        gson = new GsonBuilder()
                .setLenient()
                .setDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                .create();

        // 初始化 OkHttp
        HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
        logging.setLevel(HttpLoggingInterceptor.Level.BASIC);
        httpClient = new OkHttpClient.Builder()
                .addInterceptor(logging)
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
                .build();

        // 初始化 AuthManager
        authManager = new AuthManager(this);

        // 初始化 ApiService
        apiService = new ApiService(this, gson, httpClient, authManager);

        // 初始化头像缓存目录
        AvatarUtils.init(this);
    }

    public static PatientApp getInstance() {
        return instance;
    }

    public Gson getGson() {
        return gson;
    }

    public OkHttpClient getHttpClient() {
        return httpClient;
    }

    public ApiService getApiService() {
        return apiService;
    }

    public AuthManager getAuthManager() {
        return authManager;
    }

    // ============ 临时信号数据（用于采集→诊断跳转）============
    private static double[][] pendingSignal;
    private static int pendingSamplingRate;
    private static com.google.gson.JsonObject pendingPatientInfo;

    public static void setPendingSignal(double[][] signal, int samplingRate,
                                         com.google.gson.JsonObject patientInfo) {
        pendingSignal = signal;
        pendingSamplingRate = samplingRate;
        pendingPatientInfo = patientInfo;
    }

    public static double[][] getPendingSignal() {
        double[][] s = pendingSignal;
        pendingSignal = null;
        return s;
    }

    public static int getPendingSamplingRate() {
        int r = pendingSamplingRate;
        pendingSamplingRate = 0;
        return r;
    }

    public static com.google.gson.JsonObject getPendingPatientInfo() {
        com.google.gson.JsonObject p = pendingPatientInfo;
        pendingPatientInfo = null;
        return p;
    }

    /** 检查网络是否可用 */
    public static boolean isNetworkAvailable(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }
}
