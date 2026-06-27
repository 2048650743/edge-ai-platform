package com.fhgnet.patientapp.ui.ecg;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.util.EcgDataLoader;
import com.fhgnet.patientapp.widget.EcgWaveformView;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 心电速诊 — 一站式心电采集 + AI 诊断 + AI 医生问诊
 */
public class EcgCheckActivity extends BaseActivity {

    private EcgWaveformView waveformView;
    private TextView tvSignalInfo, tvStatus;
    private View llLoading, llResult, llError, llChat, btnRetry;
    private TextView tvError, tvDiagnosis, tvConfidence, tvRiskLevel, tvExplanation;
    private LinearLayout llSuggestions;
    private TextView tvSuggestionsTitle;
    private LinearLayout llChatMessages;
    private EditText etChatInput;
    private View btnChatSend;

    private EcgDataLoader.ParsedRecord currentRecord;
    private JsonObject currentDiagnosisResult;
    private final List<JsonObject> chatHistory = new ArrayList<>();
    private boolean diagnosisDone = false;

    private static final String[] ECG_FILES = {"800.dat"};

    public static void start(Context context) {
        Intent intent = new Intent(context, EcgCheckActivity.class);
        context.startActivity(intent);
    }

    public static void startWithResult(Context context, String diagnosisResultJson) {
        Intent intent = new Intent(context, EcgCheckActivity.class);
        intent.putExtra("diagnosisResult", diagnosisResultJson);
        context.startActivity(intent);
    }

    /**
     * 从采集页面直接传入信号数据启动诊断
     * 信号数据通过 PatientApp 的静态字段传递（避免 Intent 序列化问题）
     */
    public static void startWithSignal(Context context, double[][] signal,
                                        int samplingRate, JsonObject patientInfo) {
        com.fhgnet.patientapp.PatientApp.setPendingSignal(signal, samplingRate, patientInfo);
        Intent intent = new Intent(context, EcgCheckActivity.class);
        intent.putExtra("fromCollection", true);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ecg_check);
        setupToolbar("心电速诊", true);

        waveformView = findViewById(R.id.waveformView);
        tvSignalInfo = findViewById(R.id.tvSignalInfo);
        tvStatus = findViewById(R.id.tvStatus);
        llLoading = findViewById(R.id.llLoading);
        llResult = findViewById(R.id.llResult);
        llError = findViewById(R.id.llError);
        llChat = findViewById(R.id.llChat);
        btnRetry = findViewById(R.id.btnRetry);
        tvError = findViewById(R.id.tvError);
        tvDiagnosis = findViewById(R.id.tvDiagnosis);
        tvConfidence = findViewById(R.id.tvConfidence);
        tvRiskLevel = findViewById(R.id.tvRiskLevel);
        tvExplanation = findViewById(R.id.tvExplanation);
        llSuggestions = findViewById(R.id.llSuggestions);
        tvSuggestionsTitle = findViewById(R.id.tvSuggestionsTitle);
        llChatMessages = findViewById(R.id.llChatMessages);
        etChatInput = findViewById(R.id.etChatInput);
        btnChatSend = findViewById(R.id.btnChatSend);

        btnRetry.setOnClickListener(v -> startDiagnosis());
        btnChatSend.setOnClickListener(v -> sendChatMessage());

        // 检查是否有从采集页面传入的信号
        boolean fromCollection = getIntent().getBooleanExtra("fromCollection", false);
        if (fromCollection) {
            double[][] signal = com.fhgnet.patientapp.PatientApp.getPendingSignal();
            int sr = com.fhgnet.patientapp.PatientApp.getPendingSamplingRate();
            com.google.gson.JsonObject pi = com.fhgnet.patientapp.PatientApp.getPendingPatientInfo();
            if (signal != null) {
                currentRecord = new EcgDataLoader.ParsedRecord();
                currentRecord.signal = signal;
                currentRecord.samplingRate = sr > 0 ? sr : 250;
                currentRecord.leadNames = new String[]{"ECG1", "ECG2"};
                currentRecord.recordName = "采集信号";

                waveformView.setSignal(signal[0], currentRecord.samplingRate);
                tvSignalInfo.setVisibility(View.GONE);

                startDiagnosis();
                return;
            }
        }

        // 检查是否有传入的诊断结果
        String passedResult = getIntent().getStringExtra("diagnosisResult");
        if (passedResult != null && !passedResult.isEmpty()) {
            try {
                com.google.gson.JsonObject result = com.google.gson.JsonParser.parseString(passedResult).getAsJsonObject();
                currentDiagnosisResult = result;
                btnRetry.setVisibility(View.VISIBLE);
                btnRetry.setEnabled(true);
                diagnosisDone = true;
                showResult(result);
                llLoading.setVisibility(View.GONE);
                tvStatus.setText("✅ 诊断完成");
                tvStatus.setTextColor(getResources().getColor(R.color.green, null));
                return;
            } catch (Exception ignored) {}
        }

        loadAndDiagnose();
    }

    private void loadAndDiagnose() {
        new Thread(() -> {
            try {
                runOnUi(() -> {
                    tvStatus.setText("正在加载心电数据...");
                    llLoading.setVisibility(View.VISIBLE);
                });

                // 从 assets 随机加载 ECG 文件
                String[] files = getAssets().list("ecg_data");
                if (files == null || files.length == 0) {
                    runOnUi(() -> showError("未找到心电数据文件"));
                    return;
                }

                // 筛选 .dat 文件
                List<String> datFiles = new ArrayList<>();
                for (String f : files) {
                    if (f.toLowerCase().endsWith(".dat")) {
                        datFiles.add(f);
                    }
                }
                if (datFiles.isEmpty()) {
                    runOnUi(() -> showError("未找到 .dat 心电数据文件"));
                    return;
                }

                String selectedFile = datFiles.get(new Random().nextInt(datFiles.size()));
                currentRecord = EcgDataLoader.loadRecord(getAssets(), selectedFile);

                runOnUi(() -> {
                    tvSignalInfo.setVisibility(View.GONE);

                    // 显示波形（导联1）
                    waveformView.setSignal(currentRecord.signal[0], currentRecord.samplingRate);
                });

                // 开始诊断
                startDiagnosis();

            } catch (Exception e) {
                runOnUi(() -> showError("加载心电数据失败: " + e.getMessage()));
            }
        }).start();
    }

    private void startDiagnosis() {
        if (currentRecord == null) return;

        new Thread(() -> {
            try {
                runOnUi(() -> {
                    tvStatus.setText("正在分析心电数据...");
                    tvStatus.setTextColor(getResources().getColor(R.color.blue, null));
                    llLoading.setVisibility(View.VISIBLE);
                    llResult.setVisibility(View.GONE);
                    llError.setVisibility(View.GONE);
                    btnRetry.setVisibility(View.GONE);
                    diagnosisDone = false;
                });

                // 构建患者信息
                JsonObject patientInfo = new JsonObject();
                if (auth.getCurrentUser() != null) {
                    String gender = auth.getCurrentUser().getGender();
                    Integer age = auth.getCurrentUser().getAge();
                    String medicalHistory = auth.getCurrentUser().getMedicalHistory();
                    if (gender != null) patientInfo.addProperty("gender", gender);
                    if (age != null) patientInfo.addProperty("age", age);
                    if (medicalHistory != null) patientInfo.addProperty("medicalHistory", medicalHistory);
                }

                String patientId = auth.getPatientId();
                if (TextUtils.isEmpty(patientId)) {
                    runOnUi(() -> showError("缺少患者信息，请先登录"));
                    return;
                }

                // 调用简化诊断 API
                ApiResponse<JsonObject> response = api.simpleDiagnosis(
                        patientId,
                        currentRecord.samplingRate,
                        currentRecord.signal,
                        patientInfo);

                currentDiagnosisResult = response.getData();

                if (currentDiagnosisResult != null) {
                    runOnUi(() -> showResult(currentDiagnosisResult));
                } else {
                    runOnUi(() -> showError("诊断结果为空"));
                }

            } catch (Exception e) {
                runOnUi(() -> showError("诊断失败: " + (e.getMessage() != null ? e.getMessage() : "未知错误")));
            }
        }).start();
    }

    private void showResult(JsonObject result) {
        llLoading.setVisibility(View.GONE);
        llResult.setVisibility(View.VISIBLE);
        btnRetry.setVisibility(View.VISIBLE);
        btnRetry.setEnabled(true);
        diagnosisDone = true;

        // 诊断结论
        String diagnosis = getJsonString(result, "diagnosis", "无法给出明确诊断");
        tvDiagnosis.setText(diagnosis);

        // 置信度
        double confidence = getJsonDouble(result, "confidence", 0);
        tvConfidence.setText(String.format("置信度: %.1f%%", confidence * 100));

        // 风险等级
        String riskLevel = getJsonString(result, "riskLevel", "LOW");
        int riskColor;
        String riskText;
        switch (riskLevel.toUpperCase()) {
            case "HIGH":
                riskColor = getResources().getColor(R.color.red, null);
                riskText = "🔴 高风险 — 建议立即就医";
                break;
            case "MEDIUM":
                riskColor = getResources().getColor(R.color.orange, null);
                riskText = "🟡 中风险 — 建议尽快复查";
                break;
            default:
                riskColor = getResources().getColor(R.color.green, null);
                riskText = "🟢 低风险 — 常规关注即可";
                break;
        }
        tvRiskLevel.setText(riskText);
        tvRiskLevel.setBackgroundColor(getResources().getColor(R.color.bg_card, null));
        tvRiskLevel.setTextColor(riskColor);

        // 诊断解释
        String explanation = getJsonString(result, "explanation", "");
        tvExplanation.setText(explanation);

        // 建议列表
        if (result.has("suggestions") && result.get("suggestions").isJsonArray()) {
            JsonArray suggestions = result.getAsJsonArray("suggestions");
            if (suggestions.size() > 0) {
                tvSuggestionsTitle.setVisibility(View.VISIBLE);
                llSuggestions.removeAllViews();
                for (int i = 0; i < suggestions.size(); i++) {
                    String suggestion = suggestions.get(i).getAsString();
                    View item = LayoutInflater.from(this)
                            .inflate(R.layout.item_advice_compact, llSuggestions, false);
                    TextView tvContent = item.findViewById(R.id.tvContent);
                    tvContent.setText((i + 1) + ". " + suggestion);
                    llSuggestions.addView(item);
                }
            }
        }

        // 状态
        tvStatus.setText("✅ 诊断完成");
        tvStatus.setTextColor(getResources().getColor(R.color.green, null));

        // 显示 AI 问诊
        String diagnosisContext = result.toString();
        llChat.setVisibility(View.VISIBLE);

        // 添加初始 AI 消息
        addChatMessage("assistant", "您好，我是 AI 医生。以上是根据您的心电数据给出的初步诊断结果。如果您有任何疑问或想了解更多细节，请随时提问。");
    }

    private void sendChatMessage() {
        if (!diagnosisDone || currentDiagnosisResult == null) return;

        String message = etChatInput.getText().toString().trim();
        if (message.isEmpty()) return;

        etChatInput.setText("");
        addChatMessage("user", message);

        // 禁用发送按钮
        btnChatSend.setEnabled(false);

        new Thread(() -> {
            try {
                String patientId = auth.getPatientId();
                if (TextUtils.isEmpty(patientId)) {
                    runOnUi(() -> addChatMessage("assistant", "请先登录后再使用 AI 问诊功能"));
                    btnChatSend.setEnabled(true);
                    return;
                }

                // 构建历史记录
                JsonArray history = new JsonArray();
                for (JsonObject msg : chatHistory) {
                    history.add(msg);
                }

                JsonObject diagnosisContext = new JsonObject();
                if (currentDiagnosisResult != null) {
                    diagnosisContext.addProperty("diagnosis",
                            getJsonString(currentDiagnosisResult, "diagnosis", ""));
                    diagnosisContext.addProperty("confidence",
                            getJsonDouble(currentDiagnosisResult, "confidence", 0));
                    diagnosisContext.addProperty("riskLevel",
                            getJsonString(currentDiagnosisResult, "riskLevel", "LOW"));
                    diagnosisContext.addProperty("explanation",
                            getJsonString(currentDiagnosisResult, "explanation", ""));
                    if (currentDiagnosisResult.has("suggestions")) {
                        diagnosisContext.add("suggestions", currentDiagnosisResult.get("suggestions"));
                    }
                }

                ApiResponse<JsonObject> response = api.aiChat(
                        patientId, message, diagnosisContext, history);

                JsonObject data = response.getData();
                if (data != null) {
                    String reply = getJsonString(data, "reply", "抱歉，AI 医生暂时无法回答");
                    // 建议
                    JsonArray suggestions = data.has("suggestions") && data.get("suggestions").isJsonArray()
                            ? data.getAsJsonArray("suggestions") : null;
                    String finalReply = reply;
                    runOnUi(() -> addChatMessage("assistant", finalReply));
                } else {
                    runOnUi(() -> addChatMessage("assistant", "抱歉，AI 医生暂时无法回答，请稍后再试"));
                }

            } catch (Exception e) {
                runOnUi(() -> addChatMessage("assistant", "网络连接失败，请检查网络后重试"));
            } finally {
                runOnUi(() -> btnChatSend.setEnabled(true));
            }
        }).start();
    }

    private void addChatMessage(String role, String content) {
        // 保存到聊天历史
        JsonObject msg = new JsonObject();
        msg.addProperty("role", role);
        msg.addProperty("content", content);
        chatHistory.add(msg);

        // 显示到界面
        View bubble = LayoutInflater.from(this)
                .inflate(R.layout.item_chat_bubble, llChatMessages, false);

        TextView tvRole = bubble.findViewById(R.id.tvRole);
        TextView tvContent = bubble.findViewById(R.id.tvContent);
        View bubbleBg = bubble.findViewById(R.id.bubble);

        if ("user".equals(role)) {
            tvRole.setText("您");
            tvRole.setTextColor(getResources().getColor(R.color.blue, null));
            tvContent.setText(content);
            bubbleBg.setBackgroundResource(R.drawable.bg_icon_blue_light);
        } else {
            tvRole.setText("AI 医生");
            tvRole.setTextColor(getResources().getColor(R.color.green, null));
            tvContent.setText(content);
            bubbleBg.setBackgroundResource(R.drawable.bg_icon_green_light);
        }

        llChatMessages.addView(bubble);
    }

    private void showError(String message) {
        llLoading.setVisibility(View.GONE);
        llError.setVisibility(View.VISIBLE);
        btnRetry.setVisibility(View.VISIBLE);
        btnRetry.setEnabled(true);
        tvError.setText(message);
        tvStatus.setText("❌ " + message);
        tvStatus.setTextColor(getResources().getColor(R.color.red, null));
    }

    private String getJsonString(JsonObject obj, String key, String defaultValue) {
        if (obj != null && obj.has(key) && !obj.get(key).isJsonNull()) {
            return obj.get(key).getAsString();
        }
        return defaultValue;
    }

    private double getJsonDouble(JsonObject obj, String key, double defaultValue) {
        if (obj != null && obj.has(key) && !obj.get(key).isJsonNull()) {
            return obj.get(key).getAsDouble();
        }
        return defaultValue;
    }
}
