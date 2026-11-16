package com.fhgnet.patientapp.data.api;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import com.fhgnet.patientapp.data.model.Advice;
import com.fhgnet.patientapp.data.model.AgentResult;
import com.fhgnet.patientapp.data.model.AgentStep;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.data.model.Case;
import com.fhgnet.patientapp.data.model.Device;
import com.fhgnet.patientapp.data.model.DiagnosisRecord;
import com.fhgnet.patientapp.data.model.EcgWaveform;
import com.fhgnet.patientapp.data.model.FollowupPlan;
import com.fhgnet.patientapp.data.model.LoginRequest;
import com.fhgnet.patientapp.data.model.LoginResponse;
import com.fhgnet.patientapp.data.model.RegisterRequest;
import com.fhgnet.patientapp.data.model.Tenant;
import com.fhgnet.patientapp.data.model.TrendPoint;
import com.fhgnet.patientapp.data.model.User;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * API 服务：基于 OkHttp + Gson 实现，复刻 RN 端 ApiService
 */
public class ApiService {

    private static final String TAG = "ApiService";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");

    private final Context context;
    private final Gson gson;
    private final OkHttpClient httpClient;
    private final AuthManager authManager;

    private UnauthorizedCallback unauthorizedCallback;

    public interface UnauthorizedCallback {
        void onUnauthorized();
    }

    public ApiService(Context context, Gson gson, OkHttpClient httpClient, AuthManager authManager) {
        this.context = context.getApplicationContext();
        this.gson = gson;
        this.httpClient = httpClient;
        this.authManager = authManager;
    }

    public void setUnauthorizedCallback(UnauthorizedCallback callback) {
        this.unauthorizedCallback = callback;
    }

    private String getBaseUrl() {
        return authManager.getBaseUrl();
    }

    /** 统一请求方法 */
    private <T> ApiResponse<T> request(String endpoint, String method, Object body, Class<T> clazz)
            throws IOException {
        String url = getBaseUrl() + endpoint;

        Request.Builder builder = new Request.Builder()
                .url(url);

        String token = authManager.getToken();
        if (token != null && !token.isEmpty()) {
            builder.header("Authorization", "Bearer " + token);
        }

        RequestBody requestBody = null;
        if (body != null) {
            String json = gson.toJson(body);
            requestBody = RequestBody.create(json, JSON_TYPE);
        }

        switch (method.toUpperCase()) {
            case "POST":
                builder.post(requestBody != null ? requestBody : RequestBody.create("", JSON_TYPE));
                break;
            case "PUT":
                builder.put(requestBody != null ? requestBody : RequestBody.create("", JSON_TYPE));
                break;
            case "DELETE":
                if (requestBody != null) builder.delete(requestBody);
                else builder.delete();
                break;
            default:
                builder.get();
                break;
        }

        Response response = httpClient.newCall(builder.build()).execute();

        if (response.code() == 401) {
            String raw401 = "";
            try (ResponseBody rb = response.body()) {
                if (rb != null) raw401 = rb.string();
            }
            // 尝试用 refreshToken 刷新
            String newToken = refreshAccessToken();
            if (newToken != null) {
                // 重试原始请求
                builder.header("Authorization", "Bearer " + newToken);
                Response retryResponse = httpClient.newCall(builder.build()).execute();
                String rawText = "";
                try (ResponseBody rb = retryResponse.body()) {
                    if (rb != null) rawText = rb.string();
                }
                if (retryResponse.isSuccessful()) {
                    response = retryResponse;
                } else {
                    String msg = extractMessage(rawText, retryResponse.message());
                    throw new IOException(msg.isEmpty() ? "request failed" : msg);
                }
            } else {
                String msg401 = extractMessage(raw401, "登录已过期，请重新登录");
                if (unauthorizedCallback != null) unauthorizedCallback.onUnauthorized();
                throw new IOException(msg401);
            }
        }

        String rawText = "";
        try (ResponseBody rb = response.body()) {
            if (rb != null) rawText = rb.string();
        }

        if (response.code() == 403) {
            String msg = extractMessage(rawText, "无权限访问");
            throw new IOException(msg);
        }

        JsonElement element = parseJson(rawText);
        if (element != null && element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("code") && obj.has("message")) {
                int code = obj.get("code").getAsInt();
                String message = obj.has("message") ? obj.get("message").getAsString() : "";
                if (!response.isSuccessful() || code != 0) {
                    throw new IOException(message.isEmpty() ? "request failed" : message);
                }
                T data = null;
                if (obj.has("data") && !obj.get("data").isJsonNull()) {
                    try {
                        data = gson.fromJson(obj.get("data"), clazz);
                    } catch (Exception ignored) {
                        // 类型不匹配时忽略，data 保持 null
                    }
                }
                return new ApiResponse<>(code, message, data);
            }
        }

        if (!response.isSuccessful()) {
            String msg = extractMessage(rawText, response.message());
            throw new IOException(msg.isEmpty() ? "request failed" : msg);
        }

        T data = null;
        if (element != null && !element.isJsonNull()) {
            try {
                data = gson.fromJson(element, clazz);
            } catch (Exception ignored) {
                // 类型不匹配时忽略，data 保持 null
            }
        }
        return new ApiResponse<>(0, "OK", data);
    }

    /** 列表请求 */
    private <T> ApiResponse<List<T>> requestList(String endpoint, String method, Object body, Class<T> clazz)
            throws IOException {
        String url = getBaseUrl() + endpoint;

        Request.Builder builder = new Request.Builder().url(url);

        String token = authManager.getToken();
        if (token != null && !token.isEmpty()) {
            builder.header("Authorization", "Bearer " + token);
        }

        RequestBody requestBody = null;
        if (body != null) {
            requestBody = RequestBody.create(gson.toJson(body), JSON_TYPE);
        }

        switch (method.toUpperCase()) {
            case "POST":
                builder.post(requestBody != null ? requestBody : RequestBody.create("", JSON_TYPE));
                break;
            case "PUT":
                builder.put(requestBody != null ? requestBody : RequestBody.create("", JSON_TYPE));
                break;
            case "DELETE":
                if (requestBody != null) builder.delete(requestBody);
                else builder.delete();
                break;
            default:
                builder.get();
                break;
        }

        Response response = httpClient.newCall(builder.build()).execute();

        if (response.code() == 401) {
            String raw401 = "";
            try (ResponseBody rb = response.body()) {
                if (rb != null) raw401 = rb.string();
            }
            // 尝试用 refreshToken 刷新
            String newToken = refreshAccessToken();
            if (newToken != null) {
                // 重试原始请求
                builder.header("Authorization", "Bearer " + newToken);
                Response retryResponse = httpClient.newCall(builder.build()).execute();
                String rawText = "";
                try (ResponseBody rb = retryResponse.body()) {
                    if (rb != null) rawText = rb.string();
                }
                if (retryResponse.isSuccessful()) {
                    response = retryResponse;
                } else {
                    String msg = extractMessage(rawText, retryResponse.message());
                    throw new IOException(msg.isEmpty() ? "request failed" : msg);
                }
            } else {
                String msg401 = extractMessage(raw401, "登录已过期，请重新登录");
                if (unauthorizedCallback != null) unauthorizedCallback.onUnauthorized();
                throw new IOException(msg401);
            }
        }

        String rawText = "";
        try (ResponseBody rb = response.body()) {
            if (rb != null) rawText = rb.string();
        }

        if (response.code() == 403) {
            String msg = extractMessage(rawText, "无权限访问");
            throw new IOException(msg);
        }

        JsonElement element = parseJson(rawText);
        List<T> list = new ArrayList<>();

        if (element != null && element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("code") && obj.has("message")) {
                int code = obj.get("code").getAsInt();
                String message = obj.get("message").getAsString();
                if (!response.isSuccessful() || code != 0) {
                    throw new IOException(message.isEmpty() ? "request failed" : message);
                }
                if (obj.has("data") && !obj.get("data").isJsonNull()) {
                    list = parseList(obj.get("data"), clazz);
                }
                return new ApiResponse<>(code, message, list);
            }
        }

        if (!response.isSuccessful()) {
            String msg = extractMessage(rawText, response.message());
            throw new IOException(msg.isEmpty() ? "request failed" : msg);
        }

        if (element != null && !element.isJsonNull()) {
            list = parseList(element, clazz);
        }
        return new ApiResponse<>(0, "OK", list);
    }

    private <T> List<T> parseList(JsonElement element, Class<T> clazz) {
        List<T> list = new ArrayList<>();
        if (element != null && element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            for (JsonElement e : arr) {
                list.add(gson.fromJson(e, clazz));
            }
        }
        return list;
    }

    private JsonElement parseJson(String text) {
        if (text == null || text.isEmpty()) return null;
        try {
            return JsonParser.parseString(text);
        } catch (Exception e) {
            return null;
        }
    }

    private String extractMessage(String rawText, String fallback) {
        if (rawText == null || rawText.isEmpty()) return fallback;
        JsonElement element = parseJson(rawText);
        if (element != null && element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("message")) return obj.get("message").getAsString();
        }
        return rawText;
    }

    // ============ Auth ============

    public ApiResponse<LoginResponse> login(String username, String password) throws IOException {
        return request("/api/auth/login", "POST", new LoginRequest(username, password), LoginResponse.class);
    }

    public ApiResponse<User> register(String username, String password, String realName, String tenantId) throws IOException {
        RegisterRequest req = new RegisterRequest(username, password, realName, tenantId);
        JsonObject body = gson.toJsonTree(req).getAsJsonObject();
        body.addProperty("role", "PATIENT");
        return request("/api/auth/register", "POST", body, User.class);
    }

    public ApiResponse<List<Tenant>> getPublicTenants() throws IOException {
        return requestList("/api/auth/public/tenants", "GET", null, Tenant.class);
    }

    public ApiResponse<String> logout() throws IOException {
        return request("/api/auth/logout", "POST", null, String.class);
    }

    public ApiResponse<User> getCurrentUser() throws IOException {
        return request("/api/auth/me", "GET", null, User.class);
    }

    public ApiResponse<User> updateProfile(String realName, String avatarUrl, String gender, Integer age, String phone, String medicalHistory) throws IOException {
        JsonObject body = new JsonObject();
        if (realName != null) body.addProperty("realName", realName);
        if (avatarUrl != null) body.addProperty("avatarUrl", avatarUrl);
        if (gender != null && !gender.isEmpty()) body.addProperty("gender", gender);
        if (age != null) body.addProperty("age", age);
        if (phone != null && !phone.isEmpty()) body.addProperty("phone", phone);
        if (medicalHistory != null && !medicalHistory.isEmpty()) body.addProperty("medicalHistory", medicalHistory);
        return request("/api/auth/me/profile", "PUT", body, User.class);
    }

    public ApiResponse<User> uploadAvatar(File file, String mimeType) throws IOException {
        String url = getBaseUrl() + "/api/auth/me/avatar";
        RequestBody fileBody = RequestBody.create(file, MediaType.parse(mimeType != null ? mimeType : "image/jpeg"));
        MultipartBody.Builder mb = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.getName(), fileBody);

        Request.Builder builder = new Request.Builder().url(url).post(mb.build());
        String token = authManager.getToken();
        if (token != null) builder.header("Authorization", "Bearer " + token);

        Response response = httpClient.newCall(builder.build()).execute();
        String rawText = "";
        try (ResponseBody rb = response.body()) {
            if (rb != null) rawText = rb.string();
        }

        if (response.code() == 401 || response.code() == 403) {
            String msg401 = extractMessage(rawText, "登录已过期，请重新登录");
            if (unauthorizedCallback != null) unauthorizedCallback.onUnauthorized();
            throw new IOException(msg401);
        }

        JsonElement element = parseJson(rawText);
        if (element != null && element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("code") && obj.has("message")) {
                int code = obj.get("code").getAsInt();
                String message = obj.get("message").getAsString();
                if (!response.isSuccessful() || code != 0) {
                    throw new IOException(message.isEmpty() ? "上传失败" : message);
                }
                User data = obj.has("data") && !obj.get("data").isJsonNull()
                        ? gson.fromJson(obj.get("data"), User.class) : null;
                return new ApiResponse<>(code, message, data);
            }
        }
        if (!response.isSuccessful()) throw new IOException("上传失败");
        User data = element != null ? gson.fromJson(element, User.class) : null;
        return new ApiResponse<>(0, "OK", data);
    }

    // ============ Devices ============

    public ApiResponse<List<Device>> getDevices(int page, int size) throws IOException {
        return requestList("/api/devices?page=" + page + "&size=" + size, "GET", null, Device.class);
    }

    public ApiResponse<List<Device>> getDevicesByPatient(String patientId) throws IOException {
        if (TextUtils.isEmpty(patientId)) {
            return new ApiResponse<>(0, "OK", new ArrayList<>());
        }
        ApiResponse<List<Device>> resp = requestList(
                "/api/devices/patients/" + patientId + "/bindings", "GET", null, Device.class);
        normalizeDevices(resp.getData());
        return resp;
    }

    private void normalizeDevices(List<Device> devices) {
        if (devices == null) return;
        for (Device d : devices) {
            if (d.getDeviceId() == null) d.setDeviceId(d.getId());
            if (d.getName() == null || d.getName().isEmpty()) d.setName(d.getDeviceId());
            if (d.getModel() == null) d.setModel("ECG Device");
            if (d.getStatus() == null) d.setStatus("online");
        }
    }

    public ApiResponse<String> unbindDevice(String deviceId) throws IOException {
        return request("/api/devices/" + deviceId, "DELETE", null, String.class);
    }

    public ApiResponse<String> bindDevice(String deviceId, String patientId, String alias) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("deviceId", deviceId);
        body.addProperty("patientId", patientId);
        body.addProperty("alias", alias != null ? alias : deviceId);
        return request("/api/devices/bind", "POST", body, String.class);
    }

    public ApiResponse<List<Case>> getDeviceHistory(String deviceId, int limit, int offset) throws IOException {
        return requestList("/api/devices/" + deviceId + "/history?limit=" + limit + "&offset=" + offset,
                "GET", null, Case.class);
    }

    // ============ Collections ============

    public ApiResponse<String> startCollection(String deviceId, String patientId) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("deviceId", deviceId);
        body.addProperty("patientId", patientId);
        return request("/api/collections/start", "POST", body, String.class);
    }

    public ApiResponse<List<Case>> getCollections(String patientId, int page, int size) throws IOException {
        return requestList("/api/collections/patient/" + patientId + "?page=" + page + "&size=" + size,
                "GET", null, Case.class);
    }

    // ============ Cases ============

    public ApiResponse<List<Case>> getCasesByPatient(String patientId, int page, int size) throws IOException {
        int limit = size;
        int offset = page * size;
        return requestList(
                "/api/cases/history?limit=" + limit + "&offset=" + offset + "&patientId=" + patientId,
                "GET", null, Case.class);
    }

    public ApiResponse<Case> getCaseById(String caseId) throws IOException {
        return request("/api/cases/" + caseId, "GET", null, Case.class);
    }

    public ApiResponse<EcgWaveform> getCaseSignal(String caseId) throws IOException {
        return request("/api/cases/" + caseId + "/signal", "GET", null, EcgWaveform.class);
    }

    public ApiResponse<String> analyzeEcg(String requestId, String patientId, int samplingRate,
                                           String[] leadNames, double[][] signal) throws IOException {
        JsonObject body = new JsonObject();
        if (requestId != null) body.addProperty("requestId", requestId);
        body.addProperty("patientId", patientId);
        body.addProperty("samplingRate", samplingRate);

        JsonArray leads = new JsonArray();
        if (leadNames != null) {
            for (String l : leadNames) leads.add(l);
        } else {
            leads.add("ECG-I");
            leads.add("ECG-II");
        }
        body.add("leadNames", leads);

        JsonArray signalArr = new JsonArray();
        if (signal != null) {
            for (double[] lead : signal) {
                JsonArray leadArr = new JsonArray();
                for (double v : lead) leadArr.add(v);
                signalArr.add(leadArr);
            }
        }
        body.add("signal", signalArr);

        JsonObject meta = new JsonObject();
        meta.addProperty("source", "MOBILE_DIRECT_ANALYZE");
        meta.addProperty("uploadTime", java.time.Instant.now().toString());
        body.add("metadata", meta);

        return request("/api/cases/analyses", "POST", body, String.class);
    }

    public ApiResponse<String> simulatedDeviceUpload(String deviceId, String patientId, int samplingRate,
                                                       String[] leadNames, double[][] signal) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("patientId", patientId);
        body.addProperty("samplingRate", samplingRate);

        JsonArray leads = new JsonArray();
        if (leadNames != null) {
            for (String l : leadNames) leads.add(l);
        } else {
            leads.add("ECG-I");
            leads.add("ECG-II");
        }
        body.add("leadNames", leads);

        JsonArray signalArr = new JsonArray();
        if (signal != null) {
            for (double[] lead : signal) {
                JsonArray leadArr = new JsonArray();
                for (double v : lead) leadArr.add(v);
                signalArr.add(leadArr);
            }
        }
        body.add("signal", signalArr);

        JsonObject meta = new JsonObject();
        meta.addProperty("source", "MOBILE_DEVICE_UPLOAD");
        meta.addProperty("deviceId", deviceId);
        meta.addProperty("uploadTime", java.time.Instant.now().toString());
        body.add("metadata", meta);

        return request("/api/devices/" + deviceId + "/simulated-upload", "POST", body, String.class);
    }

    // ============ Advice ============

    public ApiResponse<List<Advice>> getAdvicesByPatient(String patientId, int page, int size) throws IOException {
        return requestList("/api/advice/patient/" + patientId + "?page=" + page + "&size=" + size,
                "GET", null, Advice.class);
    }

    public ApiResponse<Advice> acknowledgeAdvice(String adviceId) throws IOException {
        return request("/api/advice/" + adviceId + "/ack", "POST", null, Advice.class);
    }

    public ApiResponse<String> submitFeedback(String adviceId, String status, String notes) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("adviceId", adviceId);
        String mapped = status.toUpperCase();
        body.addProperty("status", mapped);
        if (notes != null) body.addProperty("reason", notes);
        return request("/api/feedback", "POST", body, String.class);
    }

    public ApiResponse<List<Advice>> getAdvicesByCase(String caseId) throws IOException {
        return requestList("/api/feedback/case/" + caseId, "GET", null, Advice.class);
    }

    // ============ Followup ============

    public ApiResponse<List<FollowupPlan>> getFollowupsByPatient(String patientId, int page, int size) throws IOException {
        return requestList("/api/followups/patient/" + patientId + "?page=" + page + "&size=" + size,
                "GET", null, FollowupPlan.class);
    }

    public ApiResponse<FollowupPlan> completeFollowup(String followupId, String reason) throws IOException {
        JsonObject body = null;
        if (reason != null) {
            body = new JsonObject();
            body.addProperty("reason", reason);
        }
        return request("/api/followups/" + followupId + "/complete", "POST", body, FollowupPlan.class);
    }

    // ============ Trends ============

    public ApiResponse<List<TrendPoint>> getTrendsByPatient(String patientId, int limit) throws IOException {
        return requestList("/api/cases/trends/" + patientId + "?limit=" + limit, "GET", null, TrendPoint.class);
    }

    // ============ Diagnosis ============

    public ApiResponse<DiagnosisRecord> getLatestDiagnosis(String caseId) throws IOException {
        return request("/api/diagnosis/" + caseId + "/latest", "GET", null, DiagnosisRecord.class);
    }

    public ApiResponse<List<DiagnosisRecord>> getDiagnosisRecords(String caseId) throws IOException {
        return requestList("/api/diagnosis/" + caseId, "GET", null, DiagnosisRecord.class);
    }

    // ============ Report ============

    public byte[] getCaseReport(String caseId, String format) throws IOException {
        String url = getBaseUrl() + "/api/cases/" + caseId + "/report?format=" + format;
        Request.Builder builder = new Request.Builder().url(url).get();
        String token = authManager.getToken();
        if (token != null) builder.header("Authorization", "Bearer " + token);

        Response response = httpClient.newCall(builder.build()).execute();
        if (!response.isSuccessful()) {
            throw new IOException("获取报告失败");
        }
        try (ResponseBody rb = response.body()) {
            if (rb == null) throw new IOException("获取报告失败");
            return rb.bytes();
        }
    }

    // ============ Agent Diagnosis (SSE) ============

    public interface SseCallback {
        void onEvent(AgentStep step);
        void onComplete();
        void onError(Exception e);
    }

    /**
     * 启动 Agent 诊断（SSE 流式）
     */
    public void startAgentDiagnosis(String patientId, String requestId, int samplingRate,
                                    double[][] signal, SseCallback callback) {
        new Thread(() -> {
            String url = getBaseUrl() + "/api/agent/diagnosis/stream";
            JsonObject body = new JsonObject();
            body.addProperty("patientId", patientId);
            body.addProperty("requestId", requestId);
            body.addProperty("samplingRate", samplingRate);

            // 后端 stream 接口契约是 [采样点][通道]，调用方传入的是 [通道][采样点]，这里转置
            JsonArray signalArr = new JsonArray();
            if (signal != null && signal.length > 0 && signal[0].length > 0) {
                int channels = signal.length;
                int samples = signal[0].length;
                for (int i = 0; i < samples; i++) {
                    JsonArray row = new JsonArray();
                    for (int c = 0; c < channels; c++) {
                        row.add(signal[c][i]);
                    }
                    signalArr.add(row);
                }
            }
            body.add("signal", signalArr);

            RequestBody requestBody = RequestBody.create(body.toString(), JSON_TYPE);
            Request.Builder builder = new Request.Builder().url(url).post(requestBody);
            String token = authManager.getToken();
            if (token != null) builder.header("Authorization", "Bearer " + token);

            // SSE 需要更长超时
            OkHttpClient sseClient = httpClient.newBuilder()
                    .readTimeout(0, TimeUnit.MILLISECONDS)
                    .build();

            try (Response response = sseClient.newCall(builder.build()).execute()) {
                if (!response.isSuccessful()) {
                    callback.onError(new IOException("Agent 诊断请求失败: " + response.code()));
                    return;
                }
                try (ResponseBody rb = response.body()) {
                    if (rb == null) {
                        callback.onError(new IOException("无法读取响应流"));
                        return;
                    }
                    java.io.InputStream is = rb.byteStream();
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(is));
                    String line;
                    StringBuilder buffer = new StringBuilder();
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data: ")) {
                            String dataStr = line.substring(6).trim();
                            if (dataStr.isEmpty() || dataStr.equals("[DONE]")) continue;
                            processSseData(dataStr, callback);
                        }
                    }
                }
                callback.onComplete();
            } catch (Exception e) {
                Log.e(TAG, "Agent SSE error", e);
                callback.onError(e instanceof IOException ? e : new IOException("Agent 诊断连接中断", e));
            }
        }, "AgentSSE").start();
    }

    private void processSseData(String dataStr, SseCallback callback) {
        try {
            JsonObject parsed = JsonParser.parseString(dataStr).getAsJsonObject();
            String step = parsed.has("step") ? parsed.get("step").getAsString() : "";
            if ("error".equals(step)) {
                String err = parsed.has("error") ? parsed.get("error").getAsString() : "Agent 诊断失败";
                callback.onError(new IOException(err));
            } else if ("completed".equals(step)) {
                callback.onComplete();
            } else if (!step.isEmpty()) {
                AgentStep agentStep = gson.fromJson(parsed, AgentStep.class);
                callback.onEvent(agentStep);
            }
        } catch (Exception e) {
            Log.w(TAG, "SSE parse error: " + dataStr, e);
        }
    }

    public ApiResponse<AgentResult> getDiagnosisResult(String sessionId) throws IOException {
        return request("/api/agent/diagnosis/" + sessionId, "GET", null, AgentResult.class);
    }

    // ============ Simple Diagnosis (Patient-facing) ============

    public ApiResponse<JsonObject> simpleDiagnosis(String patientId, int samplingRate,
                                                    double[][] signal, JsonObject patientInfo) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("patientId", patientId);
        body.addProperty("samplingRate", samplingRate);

        JsonArray signalArr = new JsonArray();
        if (signal != null) {
            for (double[] lead : signal) {
                JsonArray leadArr = new JsonArray();
                for (double v : lead) leadArr.add(v);
                signalArr.add(leadArr);
            }
        }
        body.add("signal", signalArr);

        if (patientInfo != null) {
            body.add("patientInfo", patientInfo);
        }

        return request("/api/agent/diagnosis/simple", "POST", body, JsonObject.class);
    }

    // ============ AI Doctor Chat ============

    public ApiResponse<JsonObject> aiChat(String patientId, String message,
                                           JsonObject diagnosisContext,
                                           JsonArray history) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("patientId", patientId);
        body.addProperty("message", message);

        if (diagnosisContext != null) {
            body.add("diagnosisContext", diagnosisContext);
        }

        if (history != null) {
            body.add("history", history);
        } else {
            body.add("history", new JsonArray());
        }

        return request("/api/agent/chat", "POST", body, JsonObject.class);
    }

    // ============ Token Refresh ============

    /** 用 refreshToken 换取新 token，成功则更新本地存储 */
    private String refreshAccessToken() {
        String refreshToken = authManager.getRefreshToken();
        if (refreshToken == null || refreshToken.isEmpty()) return null;
        try {
            String url = authManager.getBaseUrl() + "/api/auth/refresh";
            RequestBody body = RequestBody.create(
                    "{\"refreshToken\":\"" + refreshToken + "\"}",
                    JSON_TYPE
            );
            Request request = new Request.Builder().url(url).post(body).build();
            Response resp = httpClient.newCall(request).execute();
            if (!resp.isSuccessful()) return null;
            String raw = "";
            try (ResponseBody rb = resp.body()) { if (rb != null) raw = rb.string(); }
            JsonElement el = parseJson(raw);
            if (el != null && el.isJsonObject()) {
                JsonObject obj = el.getAsJsonObject();
                if (obj.has("token")) {
                    String newToken = obj.get("token").getAsString();
                    authManager.updateToken(newToken);
                    String newRefresh = obj.has("refreshToken") ? obj.get("refreshToken").getAsString() : null;
                    if (newRefresh != null) {
                        authManager.saveLogin(newToken, newRefresh, authManager.getCurrentUser());
                    }
                    Log.d(TAG, "Token refreshed successfully");
                    return newToken;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Token refresh failed", e);
        }
        return null;
    }

    // ============ Password Change ============

    public ApiResponse<String> changePassword(String oldPassword, String newPassword) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("oldPassword", oldPassword);
        body.addProperty("newPassword", newPassword);
        return request("/api/auth/me/password", "PUT", body, String.class);
    }
}
