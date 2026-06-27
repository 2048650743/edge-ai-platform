package com.fhgnet.patientapp.util;

import android.content.Context;
import android.text.TextUtils;

import com.fhgnet.patientapp.data.api.AuthManager;

/**
 * 头像 URL 工具，复刻 RN 端 avatar.ts
 */
public class AvatarUtils {

    private static Context appContext;

    public static void init(Context context) {
        appContext = context.getApplicationContext();
    }

    /**
     * 获取完整头像 URL
     * @param avatarUrl 后端返回的相对/绝对路径
     * @return 完整 URL，或 null 表示使用默认头像
     */
    public static String getFullAvatarUrl(String avatarUrl) {
        if (TextUtils.isEmpty(avatarUrl) || "/default-avatar.svg".equals(avatarUrl)) {
            return null;
        }
        if (avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://")) {
            return avatarUrl;
        }
        if (avatarUrl.startsWith("/")) {
            String baseUrl = AuthManager.DEFAULT_BASE_URL;
            if (appContext != null) {
                com.fhgnet.patientapp.PatientApp app = (com.fhgnet.patientapp.PatientApp) appContext.getApplicationContext();
                baseUrl = app.getAuthManager().getBaseUrl();
            }
            return baseUrl + avatarUrl;
        }
        return avatarUrl;
    }
}
