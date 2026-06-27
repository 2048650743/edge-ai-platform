package com.fhgnet.patientapp.ui.casedetail;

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
import com.fhgnet.patientapp.data.model.Advice;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.data.model.Case;
import com.fhgnet.patientapp.data.model.DiagnosisRecord;
import com.fhgnet.patientapp.data.model.EcgWaveform;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.util.DateUtils;
import com.fhgnet.patientapp.util.DiagnosisUtils;
import com.fhgnet.patientapp.widget.EcgWaveformView;

import java.util.ArrayList;
import java.util.List;

/**
 * 诊断详情
 */
public class CaseDetailActivity extends BaseActivity {

    private SwipeRefreshLayout refresh;
    private View llLoading;
    private View llContent;
    private TextView tvDiagnosis, tvDate, tvRisk, tvConfidence, tvDoctor, tvNotes;
    private EcgWaveformView waveformView;
    private LinearLayout llAdvices;
    private View llNoWaveform;

    private String caseId;
    private Case caseItem;

    public static void start(Context context, String caseId) {
        Intent intent = new Intent(context, CaseDetailActivity.class);
        intent.putExtra("caseId", caseId);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_case_detail);
        setupToolbar(R.string.case_detail_title, true);

        caseId = getIntent().getStringExtra("caseId");
        if (TextUtils.isEmpty(caseId)) {
            finish();
            return;
        }

        refresh = findViewById(R.id.refresh);
        llLoading = findViewById(R.id.llLoading);
        llContent = findViewById(R.id.llContent);
        tvDiagnosis = findViewById(R.id.tvDiagnosis);
        tvDate = findViewById(R.id.tvDate);
        tvRisk = findViewById(R.id.tvRisk);
        tvConfidence = findViewById(R.id.tvConfidence);
        tvDoctor = findViewById(R.id.tvDoctor);
        tvNotes = findViewById(R.id.tvNotes);
        waveformView = findViewById(R.id.waveformView);
        llAdvices = findViewById(R.id.llAdvices);
        llNoWaveform = findViewById(R.id.llNoWaveform);

        refresh.setOnRefreshListener(this::loadData);
        loadData();
    }

    private void loadData() {
        llLoading.setVisibility(View.VISIBLE);
        llContent.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                ApiResponse<Case> caseRes = api.getCaseById(caseId);
                caseItem = caseRes.getData();
                if (caseItem == null) {
                    runOnUi(() -> {
                        llLoading.setVisibility(View.GONE);
                        refresh.setRefreshing(false);
                        toast(getString(R.string.trend_load_failed));
                    });
                    return;
                }

                // 并行加载：波形、诊断、建议
                EcgWaveform waveform = null;
                DiagnosisRecord diagnosis = null;
                List<Advice> advices = new ArrayList<>();
                try {
                    ApiResponse<EcgWaveform> wfRes = api.getCaseSignal(caseId);
                    waveform = wfRes.getData();
                } catch (Exception ignored) {
                }
                try {
                    ApiResponse<DiagnosisRecord> diagRes = api.getLatestDiagnosis(caseId);
                    diagnosis = diagRes.getData();
                } catch (Exception ignored) {
                }
                try {
                    String patientId = auth.getPatientId();
                    if (patientId != null) {
                        ApiResponse<List<Advice>> advRes = api.getAdvicesByPatient(patientId, 0, 100);
                        if (advRes.getData() != null) {
                            for (Advice a : advRes.getData()) {
                                if (caseId.equals(a.getCaseId())) advices.add(a);
                            }
                            if (advices.isEmpty()) advices.addAll(advRes.getData());
                        }
                    }
                } catch (Exception ignored) {
                }

                final EcgWaveform finalWf = waveform;
                final DiagnosisRecord finalDiag = diagnosis;
                runOnUi(() -> {
                    llLoading.setVisibility(View.GONE);
                    refresh.setRefreshing(false);
                    llContent.setVisibility(View.VISIBLE);
                    renderCase(caseItem, finalDiag, finalWf, advices);
                });
            } catch (Exception e) {
                runOnUi(() -> {
                    llLoading.setVisibility(View.GONE);
                    refresh.setRefreshing(false);
                    toast(getString(R.string.trend_load_failed));
                });
            }
        }).start();
    }

    private void renderCase(Case c, DiagnosisRecord diag, EcgWaveform wf, List<Advice> advices) {
        // 诊断结果（优先使用医生纠正后的结果）
        String label;
        if (diag != null) {
            label = DiagnosisUtils.getDiagnosisLabel(diag.getDisplayLabel(), diag.getDisplayClass());
        } else {
            label = DiagnosisUtils.getDiagnosisLabel(c.getDisplayLabel(), null);
        }
        tvDiagnosis.setText(label);

        // 日期
        tvDate.setText(c.getCreatedAt() != null ? DateUtils.formatDateTime(c.getCreatedAt()) : "-");

        // 风险等级（优先使用医生纠正后的结果）
        String risk = diag != null ? diag.getDisplayRiskLevel() : c.getDisplayRiskLevel();
        if (risk == null) risk = "UNKNOWN";
        int color;
        String text;
        switch (risk.toUpperCase()) {
            case "HIGH":
                color = getResources().getColor(R.color.red, null);
                text = getString(R.string.risk_high);
                break;
            case "MEDIUM":
                color = getResources().getColor(R.color.orange, null);
                text = getString(R.string.risk_medium);
                break;
            case "LOW":
                color = getResources().getColor(R.color.green, null);
                text = getString(R.string.risk_low);
                break;
            default:
                color = getResources().getColor(R.color.text_tertiary, null);
                text = getString(R.string.unknown);
                break;
        }
        tvRisk.setText(text);
        tvRisk.setTextColor(color);

        // 置信度
        if (diag != null && diag.getConfidence() != null) {
            tvConfidence.setVisibility(View.VISIBLE);
            tvConfidence.setText(getString(R.string.agent_confidence, diag.getConfidence() * 100));
        } else {
            tvConfidence.setVisibility(View.GONE);
        }

        // 医生信息
        if (diag != null && !TextUtils.isEmpty(diag.getDoctorName())) {
            tvDoctor.setVisibility(View.VISIBLE);
            tvDoctor.setText(getString(R.string.case_doctor, diag.getDoctorName()));
        } else {
            tvDoctor.setVisibility(View.GONE);
        }

        // 备注
        if (!TextUtils.isEmpty(c.getNotes())) {
            tvNotes.setVisibility(View.VISIBLE);
            tvNotes.setText(c.getNotes());
        } else {
            tvNotes.setVisibility(View.GONE);
        }

        // 波形
        if (wf != null && wf.getData() != null && wf.getData().length > 0) {
            waveformView.setVisibility(View.VISIBLE);
            llNoWaveform.setVisibility(View.GONE);
            waveformView.setSignal(wf.getData(), wf.getSampleRate());
        } else {
            waveformView.setVisibility(View.GONE);
            llNoWaveform.setVisibility(View.VISIBLE);
        }

        // 相关建议
        llAdvices.removeAllViews();
        if (advices.isEmpty()) {
            llAdvices.setVisibility(View.GONE);
        } else {
            llAdvices.setVisibility(View.VISIBLE);
            for (Advice a : advices) {
                View item = LayoutInflater.from(this)
                        .inflate(R.layout.item_advice_compact, llAdvices, false);
                ((TextView) item.findViewById(R.id.tvTitle))
                        .setText(getString(R.string.case_doctor_advice));
                ((TextView) item.findViewById(R.id.tvContent)).setText(a.getContent());
                llAdvices.addView(item);
            }
        }
    }
}
