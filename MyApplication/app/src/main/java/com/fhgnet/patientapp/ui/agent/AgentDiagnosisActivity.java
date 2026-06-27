package com.fhgnet.patientapp.ui.agent;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.model.AgentResult;
import com.fhgnet.patientapp.data.model.AgentStep;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.util.DiagnosisUtils;
import com.fhgnet.patientapp.util.EcgWaveformGenerator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AI Agent 诊断
 */
public class AgentDiagnosisActivity extends BaseActivity {

    private static final String[] STEP_KEYS = {"triage", "analysis", "reflection", "debate", "explanation", "review", "followup"};
    private static final Map<String, String> STEP_LABELS = new HashMap<>();

    static {
        STEP_LABELS.put("triage", "分诊评估");
        STEP_LABELS.put("analysis", "AI推理");
        STEP_LABELS.put("reflection", "自我反思");
        STEP_LABELS.put("debate", "多Agent辩论");
        STEP_LABELS.put("explanation", "诊断解释");
        STEP_LABELS.put("review", "人工审核");
        STEP_LABELS.put("followup", "随访计划");
    }

    private LinearLayout llSteps;
    private TextView tvStatus, tvDiagnosis, tvExplanation, tvConfidence, tvClinical;
    private View btnStart, llResult, llError;
    private TextView tvError;

    private String currentStep = "triage";
    private String status = "PENDING";
    private final Map<String, AgentStep> stepResults = new HashMap<>();
    private boolean started = false;

    public static void start(Context context) {
        Intent intent = new Intent(context, AgentDiagnosisActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_agent_diagnosis);
        setupToolbar(R.string.agent_title, true);

        llSteps = findViewById(R.id.llSteps);
        tvStatus = findViewById(R.id.tvStatus);
        tvDiagnosis = findViewById(R.id.tvDiagnosis);
        tvExplanation = findViewById(R.id.tvExplanation);
        tvConfidence = findViewById(R.id.tvConfidence);
        tvClinical = findViewById(R.id.tvClinical);
        btnStart = findViewById(R.id.btnStart);
        llResult = findViewById(R.id.llResult);
        llError = findViewById(R.id.llError);
        tvError = findViewById(R.id.tvError);

        renderSteps();
        btnStart.setOnClickListener(v -> startDiagnosis());
    }

    private void renderSteps() {
        llSteps.removeAllViews();
        for (String key : STEP_KEYS) {
            View item = LayoutInflater.from(this)
                    .inflate(R.layout.item_agent_step, llSteps, false);
            TextView tvName = item.findViewById(R.id.tvName);
            TextView tvState = item.findViewById(R.id.tvState);
            View vIndicator = item.findViewById(R.id.vIndicator);

            tvName.setText(STEP_LABELS.get(key));
            String state = getStepState(key);
            tvState.setText(state);
            updateStepStyle(vIndicator, tvState, state);
            llSteps.addView(item);
        }
    }

    private String getStepState(String step) {
        int currentIdx = Arrays.asList(STEP_KEYS).indexOf(currentStep);
        int stepIdx = Arrays.asList(STEP_KEYS).indexOf(step);
        if ("FAILED".equals(status) || "error".equals(currentStep)) {
            return stepIdx <= currentIdx ? "error" : "pending";
        }
        if ("completed".equals(currentStep)) return "completed";
        if (stepIdx < currentIdx) return "completed";
        if (stepIdx == currentIdx) return "running";
        return "pending";
    }

    private void updateStepStyle(View indicator, TextView tvState, String state) {
        int color;
        String text;
        switch (state) {
            case "completed":
                color = getResources().getColor(R.color.green, null);
                text = getString(R.string.agent_completed);
                break;
            case "running":
                color = getResources().getColor(R.color.blue, null);
                text = getString(R.string.agent_running);
                break;
            case "error":
                color = getResources().getColor(R.color.red, null);
                text = getString(R.string.agent_error);
                break;
            default:
                color = getResources().getColor(R.color.text_tertiary, null);
                text = getString(R.string.agent_pending);
                break;
        }
        indicator.setBackgroundColor(color);
        tvState.setText(text);
        tvState.setTextColor(color);
    }

    private void startDiagnosis() {
        if (started) return;
        String patientId = auth.getPatientId();
        if (TextUtils.isEmpty(patientId)) {
            toast(getString(R.string.agent_missing_patient));
            return;
        }

        started = true;
        btnStart.setVisibility(View.GONE);
        llError.setVisibility(View.GONE);
        llResult.setVisibility(View.GONE);
        status = "RUNNING";
        currentStep = "triage";
        stepResults.clear();
        renderSteps();
        tvStatus.setText(R.string.agent_running);
        tvStatus.setTextColor(getResources().getColor(R.color.blue, null));

        // 生成模拟信号
        int samplingRate = 250;
        double[][] signal = generateSignal(10, samplingRate);
        String requestId = "agent-" + System.currentTimeMillis();

        api.startAgentDiagnosis(patientId, requestId, samplingRate, signal, new ApiService.SseCallback() {
            @Override
            public void onEvent(AgentStep step) {
                runOnUi(() -> {
                    if (step.getStep() != null) {
                        currentStep = step.getStep();
                        stepResults.put(step.getStep(), step);
                        renderSteps();
                    }
                });
            }

            @Override
            public void onComplete() {
                runOnUi(() -> {
                    status = "COMPLETED";
                    currentStep = "completed";
                    renderSteps();
                    tvStatus.setText(R.string.agent_diagnosis_done);
                    tvStatus.setTextColor(getResources().getColor(R.color.green, null));
                    loadResult(requestId);
                });
            }

            @Override
            public void onError(Exception e) {
                runOnUi(() -> {
                    status = "FAILED";
                    renderSteps();
                    tvStatus.setText(R.string.agent_error);
                    tvStatus.setTextColor(getResources().getColor(R.color.red, null));
                    llError.setVisibility(View.VISIBLE);
                    tvError.setText(e.getMessage() != null ? e.getMessage() : getString(R.string.agent_error));
                    btnStart.setVisibility(View.VISIBLE);
                    started = false;
                });
            }
        });
    }

    private void loadResult(String requestId) {
        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<AgentResult> res = api.getDiagnosisResult(requestId);
                AgentResult result = res.getData();
                if (result != null) {
                    runOnUi(() -> renderResult(result));
                }
            } catch (Exception e) {
                runOnUi(() -> toast(getString(R.string.agent_error)));
            }
        }).start();
    }

    private void renderResult(AgentResult result) {
        llResult.setVisibility(View.VISIBLE);
        String diagnosis = result.getDiagnosis();
        tvDiagnosis.setText(diagnosis != null
                ? DiagnosisUtils.getDiagnosisLabel(diagnosis, null)
                : getString(R.string.ecg_report));
        tvExplanation.setText(result.getExplanation() != null ? result.getExplanation() : "-");
        if (result.getConfidence() != null) {
            tvConfidence.setVisibility(View.VISIBLE);
            tvConfidence.setText(getString(R.string.agent_confidence, result.getConfidence() * 100));
        } else {
            tvConfidence.setVisibility(View.GONE);
        }
        if (!TextUtils.isEmpty(result.getClinicalSignificance())) {
            tvClinical.setVisibility(View.VISIBLE);
            tvClinical.setText(getString(R.string.agent_clinical, result.getClinicalSignificance()));
        } else {
            tvClinical.setVisibility(View.GONE);
        }
    }

    private double[][] generateSignal(int durationSec, int fs) {
        int samples = durationSec * fs;
        double[] lead = new double[samples];
        for (int i = 0; i < samples; i++) {
            double t = i / (double) fs;
            double beat = Math.sin(2 * Math.PI * 1.2 * t);
            double qrs = Math.exp(-Math.pow((t % 0.833 - 0.3), 2) / 0.001) * 1.5;
            double noise = (Math.random() - 0.5) * 0.05;
            lead[i] = beat * 0.3 + qrs + noise;
        }
        return new double[][]{lead, lead};
    }
}
