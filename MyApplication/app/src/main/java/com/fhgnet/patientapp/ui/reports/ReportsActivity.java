package com.fhgnet.patientapp.ui.reports;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.data.model.Case;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.ui.casedetail.CaseDetailActivity;
import com.fhgnet.patientapp.util.DateUtils;
import com.fhgnet.patientapp.util.DiagnosisUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 诊断报告列表
 */
public class ReportsActivity extends BaseActivity {

    private SwipeRefreshLayout refresh;
    private ReportsAdapter adapter;
    private final List<Case> cases = new ArrayList<>();

    public static void start(Context context) {
        Intent intent = new Intent(context, ReportsActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reports);
        setupToolbar(R.string.reports_title, true);

        refresh = findViewById(R.id.refresh);
        RecyclerView rv = findViewById(R.id.rvReports);
        View emptyView = findViewById(R.id.llEmpty);

        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ReportsAdapter(cases, c -> {
            if (c.getId() != null) {
                CaseDetailActivity.start(this, c.getId());
            }
        });
        rv.setAdapter(adapter);

        refresh.setOnRefreshListener(this::loadCases);
        loadCases();
    }

    private void loadCases() {
        String patientId = auth.getPatientId();
        if (patientId == null) {
            refresh.setRefreshing(false);
            return;
        }
        refresh.setRefreshing(true);
        new Thread(() -> {
            try {
                ApiResponse<List<Case>> res = api.getCasesByPatient(patientId, 0, 50);
                List<Case> data = res.getData() != null ? res.getData() : new ArrayList<>();
                runOnUi(() -> {
                    cases.clear();
                    cases.addAll(data);
                    adapter.notifyDataSetChanged();
                    findViewById(R.id.llEmpty).setVisibility(cases.isEmpty() ? View.VISIBLE : View.GONE);
                    refresh.setRefreshing(false);
                });
            } catch (Exception e) {
                runOnUi(() -> {
                    refresh.setRefreshing(false);
                    toast(getString(R.string.trend_load_failed));
                });
            }
        }).start();
    }

    // ============ Adapter ============

    static class ReportsAdapter extends RecyclerView.Adapter<ReportsAdapter.VH> {
        private final List<Case> items;
        private final OnCaseClickListener listener;

        interface OnCaseClickListener {
            void onClick(Case c);
        }

        ReportsAdapter(List<Case> items, OnCaseClickListener listener) {
            this.items = items;
            this.listener = listener;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_report, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Case c = items.get(position);
            holder.bind(c);
            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onClick(c);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {
            TextView tvDiagnosis, tvDate, tvRisk;
            ImageView ivIcon;
            FrameLayout flIcon;

            VH(@NonNull View itemView) {
                super(itemView);
                tvDiagnosis = itemView.findViewById(R.id.tvDiagnosis);
                tvDate = itemView.findViewById(R.id.tvDate);
                tvRisk = itemView.findViewById(R.id.tvRisk);
                ivIcon = itemView.findViewById(R.id.ivIcon);
                flIcon = itemView.findViewById(R.id.flIcon);
            }

            void bind(Case c) {
                String label = DiagnosisUtils.getDiagnosisLabel(c.getDisplayLabel(), c.getFinalClass());
                tvDiagnosis.setText(label != null ? label : itemView.getContext().getString(R.string.ecg_report));
                tvDate.setText(c.getCreatedAt() != null ? DateUtils.formatDateTime(c.getCreatedAt()) : "-");

                String risk = c.getDisplayRiskLevel();
                int color;
                int bg;
                String text;
                if (risk == null) risk = "UNKNOWN";
                switch (risk.toUpperCase()) {
                    case "HIGH":
                        color = itemView.getContext().getResources().getColor(R.color.red, null);
                        bg = itemView.getContext().getResources().getColor(R.color.red_light, null);
                        text = itemView.getContext().getString(R.string.risk_high);
                        break;
                    case "MEDIUM":
                        color = itemView.getContext().getResources().getColor(R.color.orange, null);
                        bg = itemView.getContext().getResources().getColor(R.color.orange_light, null);
                        text = itemView.getContext().getString(R.string.risk_medium);
                        break;
                    case "LOW":
                        color = itemView.getContext().getResources().getColor(R.color.green, null);
                        bg = itemView.getContext().getResources().getColor(R.color.green_light, null);
                        text = itemView.getContext().getString(R.string.risk_low);
                        break;
                    default:
                        color = itemView.getContext().getResources().getColor(R.color.text_tertiary, null);
                        bg = itemView.getContext().getResources().getColor(R.color.divider, null);
                        text = itemView.getContext().getString(R.string.unknown);
                        break;
                }
                tvRisk.setText(text);
                tvRisk.setTextColor(color);
                tvRisk.setBackgroundColor(bg);
                ivIcon.setColorFilter(color);
            }
        }
    }
}
