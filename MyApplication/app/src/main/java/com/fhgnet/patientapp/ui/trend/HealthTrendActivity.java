package com.fhgnet.patientapp.ui.trend;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.data.model.TrendPoint;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.widget.TrendChartView;

import java.util.ArrayList;
import java.util.List;

/**
 * 健康趋势
 */
public class HealthTrendActivity extends BaseActivity {

    private SwipeRefreshLayout refresh;
    private TrendChartView chartView;
    private TextView tvAvg, tvMax, tvMin, tvBasedOn;
    private View llStats, llEmpty, llNoPatient;

    private String period = "week";
    private final List<TrendPoint> trendPoints = new ArrayList<>();

    public static void start(Context context) {
        Intent intent = new Intent(context, HealthTrendActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_health_trend);
        setupToolbar(R.string.trend_title, true);

        refresh = findViewById(R.id.refresh);
        chartView = findViewById(R.id.chartView);
        tvAvg = findViewById(R.id.tvAvg);
        tvMax = findViewById(R.id.tvMax);
        tvMin = findViewById(R.id.tvMin);
        tvBasedOn = findViewById(R.id.tvBasedOn);
        llStats = findViewById(R.id.llStats);
        llEmpty = findViewById(R.id.llEmpty);
        llNoPatient = findViewById(R.id.llNoPatient);

        // 周期切换
        findViewById(R.id.tabWeek).setOnClickListener(v -> switchPeriod("week"));
        findViewById(R.id.tabMonth).setOnClickListener(v -> switchPeriod("month"));
        findViewById(R.id.tabYear).setOnClickListener(v -> switchPeriod("year"));

        updateTabStyle();
        refresh.setOnRefreshListener(this::loadTrends);
        loadTrends();
    }

    private void switchPeriod(String p) {
        if (period.equals(p)) return;
        period = p;
        updateTabStyle();
        loadTrends();
    }

    private void updateTabStyle() {
        TextView tw = findViewById(R.id.tabWeek);
        TextView tm = findViewById(R.id.tabMonth);
        TextView ty = findViewById(R.id.tabYear);
        tw.setSelected("week".equals(period));
        tm.setSelected("month".equals(period));
        ty.setSelected("year".equals(period));
    }

    private void loadTrends() {
        String patientId = auth.getPatientId();
        if (patientId == null) {
            refresh.setRefreshing(false);
            llNoPatient.setVisibility(View.VISIBLE);
            llEmpty.setVisibility(View.GONE);
            llStats.setVisibility(View.GONE);
            chartView.setVisibility(View.GONE);
            return;
        }
        refresh.setRefreshing(true);
        int limit = "week".equals(period) ? 7 : "month".equals(period) ? 30 : 52;
        new Thread(() -> {
            try {
                ApiResponse<List<TrendPoint>> res = api.getTrendsByPatient(patientId, limit);
                List<TrendPoint> data = res.getData() != null ? res.getData() : new ArrayList<>();
                runOnUi(() -> {
                    trendPoints.clear();
                    trendPoints.addAll(data);
                    refresh.setRefreshing(false);
                    renderData();
                });
            } catch (Exception e) {
                runOnUi(() -> {
                    refresh.setRefreshing(false);
                    toast(getString(R.string.trend_load_failed));
                });
            }
        }).start();
    }

    private void renderData() {
        if (trendPoints.isEmpty()) {
            llEmpty.setVisibility(View.VISIBLE);
            llStats.setVisibility(View.GONE);
            chartView.setVisibility(View.GONE);
            llNoPatient.setVisibility(View.GONE);
            return;
        }
        llEmpty.setVisibility(View.GONE);
        llNoPatient.setVisibility(View.GONE);
        llStats.setVisibility(View.VISIBLE);
        chartView.setVisibility(View.VISIBLE);

        // 计算统计数据
        int total = 0, max = 0, min = Integer.MAX_VALUE;
        List<Integer> values = new ArrayList<>();
        for (TrendPoint p : trendPoints) {
            int hr = p.getHeartRate() != null ? p.getHeartRate() : 72;
            total += hr;
            if (hr > max) max = hr;
            if (hr < min) min = hr;
            values.add(hr);
        }
        int avg = total / trendPoints.size();
        tvAvg.setText(getString(R.string.trend_avg) + ": " + avg + " " + getString(R.string.trend_bpm));
        tvMax.setText(getString(R.string.trend_max) + ": " + max + " " + getString(R.string.trend_bpm));
        tvMin.setText(getString(R.string.trend_min) + ": " + min + " " + getString(R.string.trend_bpm));
        tvBasedOn.setText(getString(R.string.trend_based_on, trendPoints.size()));

        chartView.setData(values);
    }
}
