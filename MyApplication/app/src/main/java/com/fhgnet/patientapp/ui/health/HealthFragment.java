package com.fhgnet.patientapp.ui.health;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.fhgnet.patientapp.PatientApp;
import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.api.AuthManager;
import com.fhgnet.patientapp.data.model.Advice;
import com.fhgnet.patientapp.data.model.Case;
import com.fhgnet.patientapp.data.model.FollowupPlan;
import com.fhgnet.patientapp.ui.casedetail.CaseDetailActivity;
import com.fhgnet.patientapp.util.DateUtils;
import com.fhgnet.patientapp.util.DiagnosisUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 健康 Tab
 */
public class HealthFragment extends Fragment {

    private ApiService api;
    private AuthManager auth;

    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private TextView tvSubtitle;
    private TextView tvPendingAdvices;
    private TextView tvPendingAdvicesSub;
    private TextView tvPendingFollowups;
    private TextView tvPendingFollowupsSub;
    private LinearLayout llEcgData;
    private TextView tvEcgEmpty;
    private TextView tvEcgDiagnosis;
    private TextView tvEcgDate;
    private LinearLayout llAdvice;
    private TextView tvAdviceEmpty;
    private TextView tvAdviceCount;
    private TextView tvAdviceDate;
    private LinearLayout llFollowup;
    private TextView tvFollowupEmpty;
    private TextView tvFollowupCount;
    private TextView tvFollowupDate;
    private LinearLayout llTrend;
    private TextView tvTrendEmpty;
    private TextView tvTrendCount;
    private TextView tvTrendDate;
    private LinearLayout llRecentCases;
    private LinearLayout llCaseList;

    private Case latestCase;
    private List<Case> recentCases = new ArrayList<>();
    private List<Advice> pendingAdvices = new ArrayList<>();
    private List<FollowupPlan> upcomingFollowups = new ArrayList<>();

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PatientApp app = (PatientApp) requireActivity().getApplication();
        api = app.getApiService();
        auth = app.getAuthManager();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = null;
        try {
            view = inflater.inflate(R.layout.fragment_health, container, false);

            swipeRefresh = view.findViewById(R.id.swipeRefresh);
            progressBar = view.findViewById(R.id.progressBar);
            tvSubtitle = view.findViewById(R.id.tvSubtitle);
            tvPendingAdvices = view.findViewById(R.id.tvPendingAdvices);
            tvPendingAdvicesSub = view.findViewById(R.id.tvPendingAdvicesSub);
            tvPendingFollowups = view.findViewById(R.id.tvPendingFollowups);
            tvPendingFollowupsSub = view.findViewById(R.id.tvPendingFollowupsSub);
            llEcgData = view.findViewById(R.id.llEcgData);
            tvEcgEmpty = view.findViewById(R.id.tvEcgEmpty);
            tvEcgDiagnosis = view.findViewById(R.id.tvEcgDiagnosis);
            tvEcgDate = view.findViewById(R.id.tvEcgDate);
            llAdvice = view.findViewById(R.id.llAdvice);
            tvAdviceEmpty = view.findViewById(R.id.tvAdviceEmpty);
            tvAdviceCount = view.findViewById(R.id.tvAdviceCount);
            tvAdviceDate = view.findViewById(R.id.tvAdviceDate);
            llFollowup = view.findViewById(R.id.llFollowup);
            tvFollowupEmpty = view.findViewById(R.id.tvFollowupEmpty);
            tvFollowupCount = view.findViewById(R.id.tvFollowupCount);
            tvFollowupDate = view.findViewById(R.id.tvFollowupDate);
            llTrend = view.findViewById(R.id.llTrend);
            tvTrendEmpty = view.findViewById(R.id.tvTrendEmpty);
            tvTrendCount = view.findViewById(R.id.tvTrendCount);
            tvTrendDate = view.findViewById(R.id.tvTrendDate);
            llRecentCases = view.findViewById(R.id.llRecentCases);
            llCaseList = view.findViewById(R.id.llCaseList);

            swipeRefresh.setOnRefreshListener(this::loadData);

            // 卡片点击事件
            view.findViewById(R.id.cardEcgData).setOnClickListener(v -> switchToCollectionTab());
            view.findViewById(R.id.cardAdvice).setOnClickListener(v -> switchToCareTab());
            view.findViewById(R.id.cardFollowup).setOnClickListener(v -> switchToCareTab());
            view.findViewById(R.id.cardAgent).setOnClickListener(v -> switchToCollectionTab());
            view.findViewById(R.id.cardTrend).setOnClickListener(v ->
                    com.fhgnet.patientapp.ui.trend.HealthTrendActivity.start(requireContext()));

            // 设置欢迎语
            String name = auth.getCurrentUser() != null ? auth.getCurrentUser().getDisplayName() : "用户";
            tvSubtitle.setText(getString(R.string.health_welcome, name));

            loadData();
        } catch (Exception e) {
            android.util.Log.e("HealthFragment", "onCreateView error", e);
            if (view == null) {
                view = inflater.inflate(R.layout.fragment_health, container, false);
            }
        }
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData();
    }

    private void switchToCollectionTab() {
        if (getActivity() instanceof com.fhgnet.patientapp.ui.main.MainActivity) {
            com.google.android.material.bottomnavigation.BottomNavigationView nav =
                    getActivity().findViewById(R.id.bottomNav);
            if (nav != null) nav.setSelectedItemId(R.id.nav_collection);
        }
    }

    private void switchToCareTab() {
        if (getActivity() instanceof com.fhgnet.patientapp.ui.main.MainActivity) {
            com.google.android.material.bottomnavigation.BottomNavigationView nav =
                    getActivity().findViewById(R.id.bottomNav);
            if (nav != null) nav.setSelectedItemId(R.id.nav_care);
        }
    }

    private void loadData() {
        String patientId = auth.getPatientId();
        if (patientId == null || patientId.isEmpty()) {
            progressBar.setVisibility(View.GONE);
            swipeRefresh.setRefreshing(false);
            return;
        }

        progressBar.setVisibility(View.VISIBLE);

        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<List<Case>> casesRes =
                        api.getCasesByPatient(patientId, 0, 5);
                com.fhgnet.patientapp.data.model.ApiResponse<List<Advice>> adviceRes =
                        api.getAdvicesByPatient(patientId, 0, 20);
                com.fhgnet.patientapp.data.model.ApiResponse<List<FollowupPlan>> followupRes =
                        api.getFollowupsByPatient(patientId, 0, 20);

                List<Case> cases = casesRes.getData() != null ? casesRes.getData() : new ArrayList<>();
                List<Advice> advices = adviceRes.getData() != null ? adviceRes.getData() : new ArrayList<>();
                List<FollowupPlan> followups = followupRes.getData() != null ? followupRes.getData() : new ArrayList<>();

                latestCase = cases.isEmpty() ? null : cases.get(0);
                recentCases = cases.size() > 3 ? new ArrayList<>(cases.subList(0, 3)) : cases;
                pendingAdvices = new ArrayList<>();
                for (Advice a : advices) {
                    if ("PENDING".equals(a.getNormalizedStatus())) pendingAdvices.add(a);
                }
                upcomingFollowups = new ArrayList<>();
                for (FollowupPlan f : followups) {
                    if ("SCHEDULED".equals(f.getNormalizedStatus())) upcomingFollowups.add(f);
                }

                requireActivity().runOnUiThread(this::updateUI);
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    swipeRefresh.setRefreshing(false);
                });
            }
        }).start();
    }

    private void updateUI() {
        progressBar.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);

        // 统计
        tvPendingAdvices.setText(String.valueOf(pendingAdvices.size()));
        tvPendingAdvicesSub.setText(pendingAdvices.size() + " 条");
        tvPendingFollowups.setText(String.valueOf(upcomingFollowups.size()));
        tvPendingFollowupsSub.setText(upcomingFollowups.size() + " 次");

        // ECG 数据卡
        if (latestCase != null) {
            llEcgData.setVisibility(View.VISIBLE);
            tvEcgEmpty.setVisibility(View.GONE);
            tvEcgDiagnosis.setText(DiagnosisUtils.getDiagnosisLabel(
                    latestCase.getDisplayLabel(), latestCase.getDisplayLabel()));
            tvEcgDate.setText(DateUtils.formatDate(latestCase.getCreatedAt()));
        } else {
            llEcgData.setVisibility(View.GONE);
            tvEcgEmpty.setVisibility(View.VISIBLE);
        }

        // 医生建议卡
        if (!pendingAdvices.isEmpty()) {
            llAdvice.setVisibility(View.VISIBLE);
            tvAdviceEmpty.setVisibility(View.GONE);
            tvAdviceCount.setText(pendingAdvices.size() + " 条建议");
            tvAdviceDate.setText(DateUtils.formatDate(pendingAdvices.get(0).getCreatedAt()));
        } else {
            llAdvice.setVisibility(View.GONE);
            tvAdviceEmpty.setVisibility(View.VISIBLE);
        }

        // 随访卡
        if (!upcomingFollowups.isEmpty()) {
            llFollowup.setVisibility(View.VISIBLE);
            tvFollowupEmpty.setVisibility(View.GONE);
            tvFollowupCount.setText(upcomingFollowups.size() + " 个随访");
            tvFollowupDate.setText(DateUtils.formatDate(upcomingFollowups.get(0).getScheduledDate()));
        } else {
            llFollowup.setVisibility(View.GONE);
            tvFollowupEmpty.setVisibility(View.VISIBLE);
        }

        // 趋势卡
        if (!recentCases.isEmpty()) {
            llTrend.setVisibility(View.VISIBLE);
            tvTrendEmpty.setVisibility(View.GONE);
            tvTrendCount.setText(getString(R.string.health_diagnoses, recentCases.size()));
            tvTrendDate.setText("最近: " + DateUtils.formatDate(recentCases.get(0).getCreatedAt()));
        } else {
            llTrend.setVisibility(View.GONE);
            tvTrendEmpty.setVisibility(View.VISIBLE);
        }

        // 最近诊断列表
        llCaseList.removeAllViews();
        if (recentCases.isEmpty()) {
            llRecentCases.setVisibility(View.GONE);
        } else {
            llRecentCases.setVisibility(View.VISIBLE);
            for (Case c : recentCases) {
                View item = getLayoutInflater().inflate(R.layout.item_case_recent, llCaseList, false);
                TextView tvDiagnosis = item.findViewById(R.id.tvDiagnosis);
                TextView tvDate = item.findViewById(R.id.tvDate);
                tvDiagnosis.setText(DiagnosisUtils.getDiagnosisLabel(c.getDisplayLabel(), c.getDisplayLabel()));
                tvDate.setText(DateUtils.formatDate(c.getCreatedAt()));
                item.setOnClickListener(v -> CaseDetailActivity.start(requireContext(), c.getId()));
                llCaseList.addView(item);
            }
        }
    }
}
