package com.fhgnet.patientapp.ui.devices;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import com.fhgnet.patientapp.data.model.Device;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.util.DateUtils;
import com.fhgnet.patientapp.util.DiagnosisUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 我的设备
 */
public class DevicesActivity extends BaseActivity {

    private SwipeRefreshLayout refresh;
    private DevicesAdapter adapter;
    private final List<Device> devices = new ArrayList<>();

    // 详情区域
    private View layoutDetail;
    private TextView tvDeviceName, tvDeviceType, tvDeviceStatus;
    private LinearLayout llHistoryContainer;
    private View llEmptyHistory;
    private Device selectedDevice;

    public static void start(Context context) {
        Intent intent = new Intent(context, DevicesActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_devices);
        setupToolbar(R.string.devices_title, true);

        refresh = findViewById(R.id.refresh);
        RecyclerView rv = findViewById(R.id.rvDevices);
        View emptyView = findViewById(R.id.llEmpty);

        layoutDetail = findViewById(R.id.layoutDetail);
        tvDeviceName = findViewById(R.id.tvDeviceName);
        tvDeviceType = findViewById(R.id.tvDeviceType);
        tvDeviceStatus = findViewById(R.id.tvDeviceStatus);
        llHistoryContainer = findViewById(R.id.llHistoryContainer);
        llEmptyHistory = findViewById(R.id.llEmptyHistory);

        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new DevicesAdapter(devices, this::selectDevice);
        rv.setAdapter(adapter);

        findViewById(R.id.btnToggleConnect).setOnClickListener(v -> toggleConnection());
        findViewById(R.id.btnUnbind).setOnClickListener(v -> confirmUnbind());

        refresh.setOnRefreshListener(this::loadDevices);
        loadDevices();
    }

    private void loadDevices() {
        String patientId = auth.getPatientId();
        if (patientId == null) {
            refresh.setRefreshing(false);
            return;
        }
        refresh.setRefreshing(true);
        new Thread(() -> {
            try {
                ApiResponse<List<Device>> res = api.getDevicesByPatient(patientId);
                List<Device> data = res.getData() != null ? res.getData() : new ArrayList<>();
                runOnUi(() -> {
                    devices.clear();
                    devices.addAll(data);
                    adapter.notifyDataSetChanged();
                    findViewById(R.id.llEmpty).setVisibility(devices.isEmpty() ? View.VISIBLE : View.GONE);
                    refresh.setRefreshing(false);
                    if (!devices.isEmpty()) {
                        selectDevice(devices.get(0));
                    } else {
                        layoutDetail.setVisibility(View.GONE);
                    }
                });
            } catch (Exception e) {
                runOnUi(() -> {
                    refresh.setRefreshing(false);
                    toast(getString(R.string.trend_load_failed));
                });
            }
        }).start();
    }

    private void selectDevice(Device device) {
        selectedDevice = device;
        layoutDetail.setVisibility(View.VISIBLE);
        tvDeviceName.setText(device.getAlias() != null ? device.getAlias() : device.getDeviceId());
        tvDeviceType.setText(device.getType() != null ? device.getType() : "UNKNOWN");
        boolean connected = "connected".equalsIgnoreCase(device.getStatus());
        tvDeviceStatus.setText(connected ? R.string.devices_connected : R.string.devices_disconnected);
        tvDeviceStatus.setTextColor(connected
                ? getResources().getColor(R.color.green, null)
                : getResources().getColor(R.color.text_tertiary, null));

        loadDeviceHistory(device.getDeviceId());
    }

    private void loadDeviceHistory(String deviceId) {
        new Thread(() -> {
            try {
                ApiResponse<List<Case>> res = api.getDeviceHistory(deviceId, 10, 0);
                List<Case> data = res.getData() != null ? res.getData() : new ArrayList<>();
                runOnUi(() -> {
                    llHistoryContainer.removeAllViews();
                    if (data.isEmpty()) {
                        llEmptyHistory.setVisibility(View.VISIBLE);
                    } else {
                        llEmptyHistory.setVisibility(View.GONE);
                        for (Case c : data) {
                            View item = LayoutInflater.from(this)
                                    .inflate(R.layout.item_device_history, llHistoryContainer, false);
                            ((TextView) item.findViewById(R.id.tvTitle))
                                    .setText(DiagnosisUtils.getDiagnosisLabel(c.getSummary(), null));
                            ((TextView) item.findViewById(R.id.tvDate))
                                    .setText(c.getCreatedAt() != null ? DateUtils.formatDateTime(c.getCreatedAt()) : "-");
                            llHistoryContainer.addView(item);
                        }
                    }
                });
            } catch (Exception e) {
                runOnUi(() -> llEmptyHistory.setVisibility(View.VISIBLE));
            }
        }).start();
    }

    private void toggleConnection() {
        if (selectedDevice == null) return;
        boolean connected = "connected".equalsIgnoreCase(selectedDevice.getStatus());
        String newStatus = connected ? "online" : "connected";
        selectedDevice.setStatus(newStatus);
        selectDevice(selectedDevice);
        toast(connected ? getString(R.string.devices_disconnected) : getString(R.string.devices_device_connected));
    }

    private void confirmUnbind() {
        if (selectedDevice == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.devices_unbind_confirm)
                .setMessage(R.string.devices_unbind_msg)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (d, w) -> doUnbind())
                .show();
    }

    private void doUnbind() {
        if (selectedDevice == null) return;
        String deviceId = selectedDevice.getDeviceId();
        new Thread(() -> {
            try {
                api.unbindDevice(deviceId);
                runOnUi(() -> {
                    toast(getString(R.string.devices_unbind_done));
                    loadDevices();
                });
            } catch (Exception e) {
                runOnUi(() -> toast(getString(R.string.devices_unbind_failed)));
            }
        }).start();
    }

    // ============ Adapter ============

    static class DevicesAdapter extends RecyclerView.Adapter<DevicesAdapter.VH> {
        private final List<Device> items;
        private final OnDeviceClickListener listener;

        interface OnDeviceClickListener {
            void onClick(Device d);
        }

        DevicesAdapter(List<Device> items, OnDeviceClickListener listener) {
            this.items = items;
            this.listener = listener;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_device, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Device d = items.get(position);
            holder.bind(d);
            holder.itemView.setOnClickListener(v -> {
                if (listener != null) listener.onClick(d);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        static class VH extends RecyclerView.ViewHolder {
            TextView tvName, tvType, tvStatus;
            ImageView ivIcon;

            VH(@NonNull View itemView) {
                super(itemView);
                tvName = itemView.findViewById(R.id.tvName);
                tvType = itemView.findViewById(R.id.tvType);
                tvStatus = itemView.findViewById(R.id.tvStatus);
                ivIcon = itemView.findViewById(R.id.ivIcon);
            }

            void bind(Device d) {
                tvName.setText(d.getAlias() != null ? d.getAlias() : d.getDeviceId());
                tvType.setText(d.getType() != null ? d.getType() : "UNKNOWN");
                boolean connected = "connected".equalsIgnoreCase(d.getStatus());
                tvStatus.setText(connected ? R.string.devices_connected : R.string.devices_disconnected);
                tvStatus.setTextColor(connected
                        ? itemView.getContext().getResources().getColor(R.color.green, null)
                        : itemView.getContext().getResources().getColor(R.color.text_tertiary, null));
            }
        }
    }
}
