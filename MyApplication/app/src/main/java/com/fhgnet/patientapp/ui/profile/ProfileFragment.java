package com.fhgnet.patientapp.ui.profile;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.bumptech.glide.Glide;
import com.fhgnet.patientapp.PatientApp;
import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.api.AuthManager;
import com.fhgnet.patientapp.data.model.User;
import com.fhgnet.patientapp.ui.auth.LoginActivity;
import com.fhgnet.patientapp.util.AvatarUtils;

/**
 * 我的 Tab
 */
public class ProfileFragment extends Fragment {

    private ApiService api;
    private AuthManager auth;

    private ImageView ivAvatar;
    private TextView tvUserName, tvUserId, tvTenant;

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
        View view = inflater.inflate(R.layout.fragment_profile, container, false);

        ivAvatar = view.findViewById(R.id.ivAvatar);
        tvUserName = view.findViewById(R.id.tvUserName);
        tvUserId = view.findViewById(R.id.tvUserId);
        tvTenant = view.findViewById(R.id.tvTenant);

        view.findViewById(R.id.btnEdit).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.profile.EditProfileActivity.start(requireContext()));
        view.findViewById(R.id.btnHealthTrend).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.trend.HealthTrendActivity.start(requireContext()));
        view.findViewById(R.id.btnReports).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.reports.ReportsActivity.start(requireContext()));
        view.findViewById(R.id.btnDevices).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.devices.DevicesActivity.start(requireContext()));
        view.findViewById(R.id.btnHelp).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.profile.HelpActivity.start(requireContext()));
        view.findViewById(R.id.btnAbout).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.profile.AboutActivity.start(requireContext()));
        view.findViewById(R.id.btnChangePassword).setOnClickListener(v -> handleChangePassword());
        view.findViewById(R.id.btnLogout).setOnClickListener(v -> handleLogout());

        updateUserInfo();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        updateUserInfo();
    }

    private void updateUserInfo() {
        User user = auth.getCurrentUser();
        if (user == null) return;

        tvUserName.setText(user.getDisplayName());
        String patientId = user.getPatientId();
        if (patientId != null && !patientId.isEmpty()) {
            tvUserId.setText(getString(R.string.profile_user_id, patientId));
        } else {
            tvUserId.setText(getString(R.string.profile_user_id_unassigned));
        }

        if (user.getTenantId() != null && !user.getTenantId().isEmpty()) {
            tvTenant.setVisibility(View.VISIBLE);
            tvTenant.setText(getString(R.string.profile_tenant, user.getTenantId()));
        } else {
            tvTenant.setVisibility(View.GONE);
        }

        // 加载头像
        String avatarUrl = AvatarUtils.getFullAvatarUrl(user.getAvatarUrl());
        if (avatarUrl != null && !avatarUrl.isEmpty()) {
            Glide.with(this)
                    .load(avatarUrl)
                    .placeholder(R.drawable.ic_default_avatar)
                    .error(R.drawable.ic_default_avatar)
                    .circleCrop()
                    .into(ivAvatar);
        } else {
            ivAvatar.setImageResource(R.drawable.ic_default_avatar);
        }
    }

    private void handleChangePassword() {
        android.view.View dialogView = getLayoutInflater().inflate(R.layout.dialog_change_password, null);
        android.widget.EditText etOldPw = dialogView.findViewById(R.id.etOldPassword);
        android.widget.EditText etNewPw = dialogView.findViewById(R.id.etNewPassword);

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.profile_change_password_title)
                .setView(dialogView)
                .setPositiveButton(R.string.profile_confirm, (d, w) -> {
                    String oldPw = etOldPw.getText().toString();
                    String newPw = etNewPw.getText().toString();
                    if (oldPw.isEmpty() || newPw.isEmpty() || newPw.length() < 6) {
                        Toast.makeText(getActivity(), getString(R.string.profile_new_password_hint), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new Thread(() -> {
                        try {
                            api.changePassword(oldPw, newPw);
                            requireActivity().runOnUiThread(() -> {
                                Toast.makeText(getActivity(), getString(R.string.profile_password_changed), Toast.LENGTH_SHORT).show();
                                auth.logout();
                                com.fhgnet.patientapp.ui.auth.LoginActivity.start(requireContext());
                                requireActivity().finishAffinity();
                            });
                        } catch (Exception e) {
                            requireActivity().runOnUiThread(() ->
                                    Toast.makeText(getActivity(), e.getMessage() != null ? e.getMessage()
                                            : getString(R.string.profile_password_change_failed), Toast.LENGTH_SHORT).show());
                        }
                    }).start();
                })
                .setNegativeButton(R.string.profile_cancel, null)
                .show();
    }

    private void handleLogout() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.profile_logout_confirm)
                .setMessage(R.string.profile_logout_msg)
                .setNegativeButton(R.string.profile_cancel, null)
                .setPositiveButton(R.string.profile_logout_btn, (d, w) -> performLogout())
                .show();
    }

    private void performLogout() {
        new Thread(() -> {
            try {
                api.logout();
            } catch (Exception ignored) {
            }
            auth.logout();
            requireActivity().runOnUiThread(() -> {
                LoginActivity.start(requireContext());
                requireActivity().finishAffinity();
            });
        }).start();
    }
}
