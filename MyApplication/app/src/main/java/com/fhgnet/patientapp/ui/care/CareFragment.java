package com.fhgnet.patientapp.ui.care;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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
import com.fhgnet.patientapp.data.model.FollowupPlan;
import com.fhgnet.patientapp.util.DateUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 健康管理 Tab
 */
public class CareFragment extends Fragment {

    private ApiService api;
    private AuthManager auth;

    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private TextView tvAdviceStat, tvFollowupStat;
    private LinearLayout tabAdvices, tabFollowups;
    private ImageView ivTabAdviceIcon, ivTabFollowupIcon;
    private TextView tvTabAdvices, tvTabFollowups;
    private LinearLayout llAdvicesList, llFollowupsList;
    private LinearLayout llEmptyAdvices, llEmptyFollowups;

    private List<Advice> advices = new ArrayList<>();
    private List<FollowupPlan> followups = new ArrayList<>();
    private boolean showAdvices = true;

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
        View view = inflater.inflate(R.layout.fragment_care, container, false);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        progressBar = view.findViewById(R.id.progressBar);
        tvAdviceStat = view.findViewById(R.id.tvAdviceStat);
        tvFollowupStat = view.findViewById(R.id.tvFollowupStat);
        tabAdvices = view.findViewById(R.id.tabAdvices);
        tabFollowups = view.findViewById(R.id.tabFollowups);
        ivTabAdviceIcon = view.findViewById(R.id.ivTabAdviceIcon);
        ivTabFollowupIcon = view.findViewById(R.id.ivTabFollowupIcon);
        tvTabAdvices = view.findViewById(R.id.tvTabAdvices);
        tvTabFollowups = view.findViewById(R.id.tvTabFollowups);
        llAdvicesList = view.findViewById(R.id.llAdvicesList);
        llFollowupsList = view.findViewById(R.id.llFollowupsList);
        llEmptyAdvices = view.findViewById(R.id.llEmptyAdvices);
        llEmptyFollowups = view.findViewById(R.id.llEmptyFollowups);

        swipeRefresh.setOnRefreshListener(this::loadData);
        tabAdvices.setOnClickListener(v -> switchTab(true));
        tabFollowups.setOnClickListener(v -> switchTab(false));

        loadData();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadData();
    }

    private void switchTab(boolean showAdvicesTab) {
        this.showAdvices = showAdvicesTab;
        if (showAdvicesTab) {
            tabAdvices.setBackgroundResource(R.drawable.bg_tab_active_green);
            ivTabAdviceIcon.setImageResource(R.drawable.ic_medical_green);
            tvTabAdvices.setTextColor(getResources().getColor(R.color.text_primary, null));
            tabFollowups.setBackgroundResource(R.drawable.bg_tab_inactive);
            ivTabFollowupIcon.setImageResource(R.drawable.ic_event_gray);
            tvTabFollowups.setTextColor(getResources().getColor(R.color.text_tertiary, null));
            llAdvicesList.setVisibility(View.VISIBLE);
            llFollowupsList.setVisibility(View.GONE);
            llEmptyAdvices.setVisibility(advices.isEmpty() ? View.VISIBLE : View.GONE);
            llEmptyFollowups.setVisibility(View.GONE);
        } else {
            tabAdvices.setBackgroundResource(R.drawable.bg_tab_inactive);
            ivTabAdviceIcon.setImageResource(R.drawable.ic_medical_gray);
            tvTabAdvices.setTextColor(getResources().getColor(R.color.text_tertiary, null));
            tabFollowups.setBackgroundResource(R.drawable.bg_tab_active_purple);
            ivTabFollowupIcon.setImageResource(R.drawable.ic_event_purple);
            tvTabFollowups.setTextColor(getResources().getColor(R.color.text_primary, null));
            llAdvicesList.setVisibility(View.GONE);
            llFollowupsList.setVisibility(View.VISIBLE);
            llEmptyAdvices.setVisibility(View.GONE);
            llEmptyFollowups.setVisibility(followups.isEmpty() ? View.VISIBLE : View.GONE);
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
                com.fhgnet.patientapp.data.model.ApiResponse<List<Advice>> adviceRes =
                        api.getAdvicesByPatient(patientId, 0, 100);
                com.fhgnet.patientapp.data.model.ApiResponse<List<FollowupPlan>> followupRes =
                        api.getFollowupsByPatient(patientId, 0, 100);
                advices = adviceRes.getData() != null ? adviceRes.getData() : new ArrayList<>();
                followups = followupRes.getData() != null ? followupRes.getData() : new ArrayList<>();

                // 按创建时间倒序排列，最新的显示在最上面
                Collections.sort(advices, (a, b) -> {
                    String dateA = a.getCreatedAt() != null ? a.getCreatedAt() : "";
                    String dateB = b.getCreatedAt() != null ? b.getCreatedAt() : "";
                    return dateB.compareTo(dateA);
                });
                Collections.sort(followups, (a, b) -> {
                    String dateA = a.getScheduledDate() != null ? a.getScheduledDate() : "";
                    String dateB = b.getScheduledDate() != null ? b.getScheduledDate() : "";
                    return dateB.compareTo(dateA);
                });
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

        int pendingAdvices = 0;
        for (Advice a : advices) {
            if ("PENDING".equals(a.getNormalizedStatus())) pendingAdvices++;
        }
        int pendingFollowups = 0;
        for (FollowupPlan f : followups) {
            if ("SCHEDULED".equals(f.getNormalizedStatus())) pendingFollowups++;
        }
        tvAdviceStat.setText(pendingAdvices + " 条待确认建议");
        tvFollowupStat.setText(pendingFollowups + " 个待完成随访");

        tvTabAdvices.setText(getString(R.string.care_advice_tab) + " (" + advices.size() + ")");
        tvTabFollowups.setText(getString(R.string.care_followup_tab) + " (" + followups.size() + ")");

        renderAdvices();
        renderFollowups();
        switchTab(showAdvices);
    }

    private void renderAdvices() {
        llAdvicesList.removeAllViews();
        if (advices.isEmpty()) {
            return;
        }
        for (Advice a : advices) {
            View card = getLayoutInflater().inflate(R.layout.item_advice, llAdvicesList, false);
            TextView tvTitle = card.findViewById(R.id.tvTitle);
            TextView tvDate = card.findViewById(R.id.tvDate);
            TextView tvContent = card.findViewById(R.id.tvContent);
            TextView tvValidUntil = card.findViewById(R.id.tvValidUntil);
            TextView tvPriority = card.findViewById(R.id.tvPriority);
            TextView tvStatus = card.findViewById(R.id.tvStatus);
            View iconBg = card.findViewById(R.id.flIcon);
            LinearLayout llAction = card.findViewById(R.id.llAction);

            tvTitle.setText(getAdviceTypeLabel(a.getType()));
            tvDate.setText(a.getCreatedAt() != null ? DateUtils.formatDate(a.getCreatedAt()) : "-");
            tvContent.setText(a.getContent() != null ? a.getContent() : "");

            String status = a.getNormalizedStatus();
            int statusColor, statusBg, statusLabel;
            switch (status) {
                case "PENDING":
                    statusColor = R.color.orange;
                    statusBg = R.color.risk_medium_bg;
                    statusLabel = R.string.advice_status_pending;
                    break;
                case "ACKNOWLEDGED":
                    statusColor = R.color.blue;
                    statusBg = R.color.blue_light;
                    statusLabel = R.string.advice_status_acknowledged;
                    break;
                case "COMPLETED":
                    statusColor = R.color.green;
                    statusBg = R.color.risk_low_bg;
                    statusLabel = R.string.advice_status_completed;
                    break;
                case "EXPIRED":
                    statusColor = R.color.red;
                    statusBg = R.color.risk_high_bg;
                    statusLabel = R.string.advice_status_expired;
                    break;
                default:
                    statusColor = R.color.text_tertiary;
                    statusBg = R.color.risk_unknown_bg;
                    statusLabel = R.string.unknown;
                    break;
            }
            tvStatus.setText(statusLabel);
            tvStatus.setTextColor(getResources().getColor(statusColor, null));
            tvStatus.setBackgroundResource(statusBg);
            iconBg.setBackgroundResource(statusBg);

            String priority = a.getNormalizedPriority();
            int priorityColor;
            String priorityText;
            switch (priority) {
                case "HIGH":
                    priorityColor = R.color.red;
                    priorityText = "高优先级";
                    break;
                case "MEDIUM":
                    priorityColor = R.color.orange;
                    priorityText = "中优先级";
                    break;
                case "LOW":
                    priorityColor = R.color.green;
                    priorityText = "低优先级";
                    break;
                default:
                    priorityColor = R.color.text_tertiary;
                    priorityText = "普通优先级";
                    break;
            }
            tvPriority.setText(priorityText);
            tvPriority.setTextColor(getResources().getColor(priorityColor, null));

            if (a.getValidUntil() != null && !a.getValidUntil().isEmpty()) {
                tvValidUntil.setVisibility(View.VISIBLE);
                tvValidUntil.setText(getString(R.string.care_valid_until, DateUtils.formatDate(a.getValidUntil())));
            } else {
                tvValidUntil.setVisibility(View.GONE);
            }

            if ("PENDING".equals(status)) {
                llAction.setVisibility(View.VISIBLE);
                llAction.setOnClickListener(v -> handleAcknowledge(a.getId()));
            } else {
                llAction.setVisibility(View.GONE);
            }

            llAdvicesList.addView(card);
        }
    }

    private void renderFollowups() {
        llFollowupsList.removeAllViews();
        if (followups.isEmpty()) {
            return;
        }
        for (FollowupPlan f : followups) {
            View card = getLayoutInflater().inflate(R.layout.item_followup, llFollowupsList, false);
            TextView tvTitle = card.findViewById(R.id.tvTitle);
            TextView tvDate = card.findViewById(R.id.tvDate);
            TextView tvContent = card.findViewById(R.id.tvContent);
            TextView tvStatus = card.findViewById(R.id.tvStatus);
            View iconBg = card.findViewById(R.id.flIcon);
            LinearLayout llAction = card.findViewById(R.id.llAction);

            tvTitle.setText(f.getTitle());
            tvDate.setText(f.getScheduledDate() != null ? DateUtils.formatDate(f.getScheduledDate()) : "未安排");
            tvContent.setText(f.getDescription() != null ? f.getDescription() : "");

            String status = f.getNormalizedStatus();
            int statusColor, statusBg, statusLabel;
            switch (status) {
                case "SCHEDULED":
                    statusColor = R.color.purple;
                    statusBg = R.color.purple_light;
                    statusLabel = R.string.followup_status_scheduled;
                    break;
                case "COMPLETED":
                    statusColor = R.color.green;
                    statusBg = R.color.risk_low_bg;
                    statusLabel = R.string.followup_status_completed;
                    break;
                case "CANCELLED":
                    statusColor = R.color.red;
                    statusBg = R.color.risk_high_bg;
                    statusLabel = R.string.followup_status_cancelled;
                    break;
                default:
                    statusColor = R.color.text_tertiary;
                    statusBg = R.color.risk_unknown_bg;
                    statusLabel = R.string.unknown;
                    break;
            }
            tvStatus.setText(statusLabel);
            tvStatus.setTextColor(getResources().getColor(statusColor, null));
            tvStatus.setBackgroundResource(statusBg);
            iconBg.setBackgroundResource(statusBg);

            if ("SCHEDULED".equals(status)) {
                llAction.setVisibility(View.VISIBLE);
                llAction.setOnClickListener(v -> handleCompleteFollowup(f.getId()));
            } else {
                llAction.setVisibility(View.GONE);
            }

            llFollowupsList.addView(card);
        }
    }

    private void handleAcknowledge(String adviceId) {
        new Thread(() -> {
            try {
                api.acknowledgeAdvice(adviceId);
                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.care_ack_success)
                            .setMessage(R.string.care_advice_acked)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                    loadData();
                });
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.care_action_failed)
                            .setMessage(e.getMessage() != null ? e.getMessage() : "")
                            .setPositiveButton(R.string.ok, null)
                            .show();
                });
            }
        }).start();
    }

    private void handleCompleteFollowup(String followupId) {
        new Thread(() -> {
            try {
                api.completeFollowup(followupId, "");
                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.care_ack_success)
                            .setMessage(R.string.care_followup_done)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                    loadData();
                });
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.care_action_failed)
                            .setMessage(e.getMessage() != null ? e.getMessage() : "")
                            .setPositiveButton(R.string.ok, null)
                            .show();
                });
            }
        }).start();
    }

    private String getAdviceTypeLabel(String type) {
        if (type == null) return "医生建议";
        switch (type.toUpperCase()) {
            case "RETEST": return "复测建议";
            case "CONSULTATION": return "就诊建议";
            case "MEDICATION": return "药物咨询";
            case "LIFESTYLE": return "生活方式建议";
            default: return "医生建议";
        }
    }
}
