package com.fhgnet.patientapp.ui.collection;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
import com.fhgnet.patientapp.data.model.Case;
import com.fhgnet.patientapp.data.model.Device;
import com.fhgnet.patientapp.ui.casedetail.CaseDetailActivity;
import com.fhgnet.patientapp.util.DateUtils;
import com.fhgnet.patientapp.util.DiagnosisUtils;
import com.fhgnet.patientapp.util.EcgWaveformGenerator;
import com.fhgnet.patientapp.widget.EcgWaveformView;

import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

/**
 * 心电采集 Tab
 */
public class CollectionFragment extends Fragment {

    private ApiService api;
    private AuthManager auth;

    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private EditText etDeviceId;
    private FrameLayout btnBind;
    private ProgressBar progressBind;
    private ImageView ivBindIcon;
    private LinearLayout llDevicesSection, llDevices;
    private LinearLayout llCollectSection;
    private LinearLayout llHistorySection, llHistory;
    private LinearLayout llEmpty;
    private EcgWaveformView waveformView;
    private Button btnCollect;
    private View vStatusDot;
    private TextView tvStatus;

    private List<Device> devices = new ArrayList<>();
    private Device selectedDevice;
    private List<Case> deviceHistory = new ArrayList<>();
    private boolean binding = false;
    private boolean recording = false;

    private Timer waveformTimer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private double[] currentSignal;
    private int signalIndex = 0;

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
        View view = inflater.inflate(R.layout.fragment_collection, container, false);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        progressBar = view.findViewById(R.id.progressBar);
        etDeviceId = view.findViewById(R.id.etDeviceId);
        btnBind = view.findViewById(R.id.btnBind);
        progressBind = view.findViewById(R.id.progressBind);
        ivBindIcon = view.findViewById(R.id.ivBindIcon);
        llDevicesSection = view.findViewById(R.id.llDevicesSection);
        llDevices = view.findViewById(R.id.llDevices);
        llCollectSection = view.findViewById(R.id.llCollectSection);
        llHistorySection = view.findViewById(R.id.llHistorySection);
        llHistory = view.findViewById(R.id.llHistory);
        llEmpty = view.findViewById(R.id.llEmpty);
        waveformView = view.findViewById(R.id.waveformView);
        btnCollect = view.findViewById(R.id.btnCollect);
        vStatusDot = view.findViewById(R.id.vStatusDot);
        tvStatus = view.findViewById(R.id.tvStatus);

        swipeRefresh.setOnRefreshListener(this::loadDevices);
        btnBind.setOnClickListener(v -> handleBindDevice());
        btnCollect.setOnClickListener(v -> toggleRecording());

        loadDevices();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        loadDevices();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        stopWaveform();
    }

    private void loadDevices() {
        String patientId = auth.getPatientId();
        if (patientId == null || patientId.isEmpty()) {
            progressBar.setVisibility(View.GONE);
            swipeRefresh.setRefreshing(false);
            return;
        }

        progressBar.setVisibility(View.VISIBLE);

        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<List<Device>> res =
                        api.getDevicesByPatient(patientId);
                devices = res.getData() != null ? res.getData() : new ArrayList<>();
                if (!devices.isEmpty()) {
                    selectedDevice = devices.get(0);
                    loadDeviceHistory(selectedDevice.getDeviceId());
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

    private void loadDeviceHistory(String deviceId) {
        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<List<Case>> res =
                        api.getDeviceHistory(deviceId, 5, 0);
                deviceHistory = res.getData() != null ? res.getData() : new ArrayList<>();
                requireActivity().runOnUiThread(this::updateHistoryUI);
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                });
            }
        }).start();
    }

    private void updateUI() {
        progressBar.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(false);

        if (devices.isEmpty()) {
            llEmpty.setVisibility(View.VISIBLE);
            llDevicesSection.setVisibility(View.GONE);
            llCollectSection.setVisibility(View.GONE);
            llHistorySection.setVisibility(View.GONE);
        } else {
            llEmpty.setVisibility(View.GONE);
            llDevicesSection.setVisibility(View.VISIBLE);
            llCollectSection.setVisibility(View.VISIBLE);
            renderDevices();
        }
    }

    private void updateHistoryUI() {
        if (deviceHistory.isEmpty()) {
            llHistorySection.setVisibility(View.GONE);
        } else {
            llHistorySection.setVisibility(View.VISIBLE);
            renderHistory();
        }
    }

    private void renderDevices() {
        llDevices.removeAllViews();
        for (Device d : devices) {
            View card = getLayoutInflater().inflate(R.layout.item_device, llDevices, false);
            TextView tvName = card.findViewById(R.id.tvName);
            TextView tvMeta = card.findViewById(R.id.tvType);
            ImageView ivIcon = card.findViewById(R.id.ivIcon);

            tvName.setText(d.getName() != null ? d.getName() :
                    (d.getModel() != null ? d.getModel() : "未知设备"));
            tvMeta.setText("设备编号: " + d.getDeviceId());

            boolean active = selectedDevice != null && selectedDevice.getDeviceId() != null
                    && selectedDevice.getDeviceId().equals(d.getDeviceId());
            card.setBackgroundResource(active ? R.drawable.bg_device_card_active : R.drawable.bg_device_card);
            if (active) {
                ivIcon.setImageResource(R.drawable.ic_bluetooth_white);
                tvName.setTextColor(getResources().getColor(R.color.red, null));
            } else {
                ivIcon.setImageResource(R.drawable.ic_bluetooth_red);
            }

            card.setOnClickListener(v -> {
                selectedDevice = d;
                renderDevices();
                loadDeviceHistory(d.getDeviceId());
            });
            llDevices.addView(card);
        }
    }

    private void renderHistory() {
        llHistory.removeAllViews();
        int limit = Math.min(deviceHistory.size(), 5);
        for (int i = 0; i < limit; i++) {
            Case c = deviceHistory.get(i);
            View item = getLayoutInflater().inflate(R.layout.item_history, llHistory, false);
            TextView tvDiagnosis = item.findViewById(R.id.tvDiagnosis);
            TextView tvDate = item.findViewById(R.id.tvDate);
            TextView tvRisk = item.findViewById(R.id.tvRisk);
            View iconBg = item.findViewById(R.id.flIcon);

            tvDiagnosis.setText(DiagnosisUtils.getDiagnosisLabel(c.getDisplayLabel(), c.getDisplayLabel()));
            tvDate.setText(c.getCreatedAt() != null ? DateUtils.formatDateTime(c.getCreatedAt()) : "-");

            String risk = c.getDisplayRiskLevel() != null ? c.getDisplayRiskLevel().toUpperCase() : "UNKNOWN";
            int color, bg, label;
            switch (risk) {
                case "HIGH":
                    color = R.color.red;
                    bg = R.color.risk_high_bg;
                    label = R.string.risk_high;
                    break;
                case "MEDIUM":
                    color = R.color.orange;
                    bg = R.color.risk_medium_bg;
                    label = R.string.risk_medium;
                    break;
                case "LOW":
                    color = R.color.green;
                    bg = R.color.risk_low_bg;
                    label = R.string.risk_low;
                    break;
                default:
                    color = R.color.text_tertiary;
                    bg = R.color.risk_unknown_bg;
                    label = R.string.risk_unknown;
                    break;
            }
            tvRisk.setText(label);
            tvRisk.setTextColor(getResources().getColor(color, null));
            tvRisk.setBackgroundResource(bg);
            iconBg.setBackgroundResource(bg);

            item.setOnClickListener(v -> CaseDetailActivity.start(requireContext(), c.getId()));
            llHistory.addView(item);
        }
    }

    private void handleBindDevice() {
        String deviceId = etDeviceId.getText().toString().trim();
        String patientId = auth.getPatientId();
        if (deviceId.isEmpty() || patientId == null) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.tip)
                    .setMessage(R.string.collection_input_device_id)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }

        setBinding(true);
        new Thread(() -> {
            try {
                api.bindDevice(deviceId, patientId, deviceId);
                requireActivity().runOnUiThread(() -> {
                    setBinding(false);
                    etDeviceId.setText("");
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.collection_bind_success)
                            .setMessage(R.string.collection_bind_success_msg)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                    loadDevices();
                });
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    setBinding(false);
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.collection_bind_failed)
                            .setMessage(e.getMessage() != null ? e.getMessage() :
                                    getString(R.string.collection_bind_failed_msg))
                            .setPositiveButton(R.string.ok, null)
                            .show();
                });
            }
        }).start();
    }

    private void setBinding(boolean binding) {
        this.binding = binding;
        progressBind.setVisibility(binding ? View.VISIBLE : View.GONE);
        ivBindIcon.setVisibility(binding ? View.GONE : View.VISIBLE);
        btnBind.setEnabled(!binding);
    }

    private void toggleRecording() {
        if (selectedDevice == null) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.tip)
                    .setMessage(R.string.collection_bind_first)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }

        if (recording) {
            stopRecording();
        } else {
            startRecording();
        }
    }

    private void startRecording() {
        recording = true;
        btnCollect.setText(R.string.collection_stop);
        btnCollect.setBackgroundResource(R.drawable.bg_collect_button_active);
        vStatusDot.setBackgroundResource(R.drawable.bg_status_dot_active);
        tvStatus.setText(R.string.collection_recording);
        waveformView.setRecording(true);
        waveformView.reset();

        currentSignal = EcgWaveformGenerator.generateContinuousECG(30); // 30秒 @ 250Hz = 7500样本
        signalIndex = 0;

        waveformTimer = new Timer();
        waveformTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (currentSignal == null || signalIndex >= currentSignal.length) {
                    currentSignal = EcgWaveformGenerator.generateContinuousECG(30);
                    signalIndex = 0;
                }
                if (signalIndex < currentSignal.length) {
                    float value = (float) currentSignal[signalIndex];
                    handler.post(() -> waveformView.pushPoint(value));
                    signalIndex++;
                }
            }
        }, 0, 40);
    }

    private void stopRecording() {
        recording = false;
        btnCollect.setText(R.string.collection_start);
        btnCollect.setBackgroundResource(R.drawable.bg_collect_button);
        vStatusDot.setBackgroundResource(R.drawable.bg_status_dot_inactive);
        tvStatus.setText(R.string.collection_ready);
        waveformView.setRecording(false);
        stopWaveform();

        // 采集完成后加载 800.dat 完整数据进行诊断
        com.fhgnet.patientapp.ui.ecg.EcgCheckActivity.start(requireContext());
    }

    private void runSimpleDiagnosis() {
        String patientId = auth.getPatientId();
        if (patientId == null || currentSignal == null) return;

        tvStatus.setText("正在分析心电数据...");
        tvStatus.setTextColor(getResources().getColor(R.color.blue, null));

        new Thread(() -> {
            try {
                // 构造信号数据（单导联转双导联）
                double[][] signal = new double[2][currentSignal.length];
                signal[0] = currentSignal;
                signal[1] = currentSignal;

                // 构建患者信息
                com.google.gson.JsonObject patientInfo = new com.google.gson.JsonObject();
                if (auth.getCurrentUser() != null) {
                    if (auth.getCurrentUser().getGender() != null)
                        patientInfo.addProperty("gender", auth.getCurrentUser().getGender());
                    if (auth.getCurrentUser().getAge() != null)
                        patientInfo.addProperty("age", auth.getCurrentUser().getAge());
                    if (auth.getCurrentUser().getMedicalHistory() != null)
                        patientInfo.addProperty("medicalHistory", auth.getCurrentUser().getMedicalHistory());
                }

                com.fhgnet.patientapp.data.model.ApiResponse<com.google.gson.JsonObject> res =
                        api.simpleDiagnosis(patientId, 250, signal, patientInfo);

                com.google.gson.JsonObject data = res.getData();
                if (data != null) {
                    String diagnosis = data.has("diagnosis") ? data.get("diagnosis").getAsString() : "";
                    String riskLevel = data.has("riskLevel") ? data.get("riskLevel").getAsString() : "LOW";
                    requireActivity().runOnUiThread(() -> {
                        tvStatus.setText("诊断完成: " + diagnosis);
                        // 点按查看详情
                        final String diag = diagnosis;
                        final String risk = riskLevel;
                        tvStatus.setOnClickListener(v -> {
                            android.content.Intent intent = new android.content.Intent(requireContext(),
                                    com.fhgnet.patientapp.ui.ecg.EcgCheckActivity.class);
                            intent.putExtra("diagnosisResult", data.toString());
                            startActivity(intent);
                        });
                    });
                }
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    tvStatus.setText("诊断失败: " + (e.getMessage() != null ? e.getMessage() : "未知错误"));
                });
            }
        }).start();
    }

    private void stopWaveform() {
        if (waveformTimer != null) {
            waveformTimer.cancel();
            waveformTimer = null;
        }
    }

    private void uploadSimulatedData() {
        if (selectedDevice == null) return;
        String patientId = auth.getPatientId();
        if (patientId == null) return;

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.collection_uploading)
                .setMessage(R.string.collection_uploading_msg)
                .setCancelable(false)
                .show();

        new Thread(() -> {
            try {
                com.fhgnet.patientapp.util.MitbihRecordParser.ParsedRecord parsed =
                        com.fhgnet.patientapp.util.MitbihRecordParser.parseRandomRecord();

                // 构造 signal 二维数组
                double[][] signal = new double[parsed.signal.size()][];
                for (int i = 0; i < parsed.signal.size(); i++) {
                    List<Double> row = parsed.signal.get(i);
                    signal[i] = new double[row.size()];
                    for (int j = 0; j < row.size(); j++) signal[i][j] = row.get(j);
                }

                String requestId = System.currentTimeMillis() + "-" +
                        Integer.toHexString(parsed.hashCode());
                api.analyzeEcg(requestId, patientId, parsed.samplingRate,
                        parsed.leadNames, signal);

                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.collection_upload_success)
                            .setMessage(R.string.collection_upload_success_msg)
                            .setPositiveButton(R.string.ok, (d, w) -> loadDeviceHistory(selectedDevice.getDeviceId()))
                            .show();
                });
            } catch (Exception e) {
                requireActivity().runOnUiThread(() -> {
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.collection_upload_failed)
                            .setMessage(e.getMessage() != null ? e.getMessage() :
                                    getString(R.string.collection_upload_failed_msg))
                            .setPositiveButton(R.string.ok, null)
                            .show();
                });
            }
        }).start();
    }
}
