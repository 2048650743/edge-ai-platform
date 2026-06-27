package com.fhgnet.patientapp.ui.auth;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.Tenant;
import com.fhgnet.patientapp.data.model.User;
import com.fhgnet.patientapp.ui.base.BaseActivity;

import java.util.List;

/**
 * 注册页
 */
public class RegisterActivity extends BaseActivity {

    private EditText etName;
    private EditText etUsername;
    private EditText etPassword;
    private EditText etConfirmPassword;
    private ImageView ivTogglePassword;
    private ImageView ivToggleConfirm;
    private Button btnRegister;
    private ProgressBar progressBar;
    private ProgressBar progressTenant;
    private TextView tvTenant;
    private LinearLayout llTenantPicker;
    private LinearLayout llTenantList;
    private ImageView ivTenantArrow;

    private List<Tenant> tenants;
    private String selectedTenantId;
    private boolean tenantListVisible = false;
    private boolean passwordVisible = false;
    private boolean confirmVisible = false;

    public static void start(Context context) {
        context.startActivity(new Intent(context, RegisterActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_register);

        etName = findViewById(R.id.etName);
        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        etConfirmPassword = findViewById(R.id.etConfirmPassword);
        ivTogglePassword = findViewById(R.id.ivTogglePassword);
        ivToggleConfirm = findViewById(R.id.ivToggleConfirm);
        btnRegister = findViewById(R.id.btnRegister);
        progressBar = findViewById(R.id.progressBar);
        progressTenant = findViewById(R.id.progressTenant);
        tvTenant = findViewById(R.id.tvTenant);
        llTenantPicker = findViewById(R.id.llTenantPicker);
        llTenantList = findViewById(R.id.llTenantList);
        ivTenantArrow = findViewById(R.id.ivTenantArrow);

        ivTogglePassword.setOnClickListener(v -> togglePassword(etPassword, ivTogglePassword, passwordVisible = !passwordVisible));
        ivToggleConfirm.setOnClickListener(v -> togglePassword(etConfirmPassword, ivToggleConfirm, confirmVisible = !confirmVisible));
        btnRegister.setOnClickListener(v -> handleRegister());
        llTenantPicker.setOnClickListener(v -> toggleTenantList());
        findViewById(R.id.tvBackLogin).setOnClickListener(v -> finish());

        loadTenants();
    }

    private void togglePassword(EditText et, ImageView iv, boolean visible) {
        if (visible) {
            et.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
            iv.setImageResource(R.drawable.ic_visibility);
        } else {
            et.setTransformationMethod(PasswordTransformationMethod.getInstance());
            iv.setImageResource(R.drawable.ic_visibility_off);
        }
        et.setSelection(et.getText().length());
    }

    private void loadTenants() {
        progressTenant.setVisibility(View.VISIBLE);
        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<List<Tenant>> resp = api.getPublicTenants();
                tenants = resp.getData();
                runOnUiThread(() -> {
                    progressTenant.setVisibility(View.GONE);
                    if (tenants != null && !tenants.isEmpty()) {
                        selectedTenantId = tenants.get(0).getId();
                        tvTenant.setText(tenants.get(0).getName());
                        tvTenant.setTextColor(getColor(R.color.text_primary));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> progressTenant.setVisibility(View.GONE));
            }
        }).start();
    }

    private void toggleTenantList() {
        if (tenants == null || tenants.isEmpty()) return;
        tenantListVisible = !tenantListVisible;
        llTenantList.setVisibility(tenantListVisible ? View.VISIBLE : View.GONE);
        ivTenantArrow.setImageResource(tenantListVisible ? R.drawable.ic_arrow_up : R.drawable.ic_arrow_down);
        if (tenantListVisible) renderTenantList();
    }

    private void renderTenantList() {
        llTenantList.removeAllViews();
        for (Tenant t : tenants) {
            View item = getLayoutInflater().inflate(R.layout.item_tenant_picker, llTenantList, false);
            TextView tvName = item.findViewById(R.id.tvName);
            ImageView ivCheck = item.findViewById(R.id.ivCheck);
            tvName.setText(t.getName());
            boolean selected = t.getId().equals(selectedTenantId);
            ivCheck.setVisibility(selected ? View.VISIBLE : View.GONE);
            item.setBackgroundColor(selected ? getColor(R.color.green_light) : getColor(R.color.bg_card));
            item.setOnClickListener(v -> {
                selectedTenantId = t.getId();
                tvTenant.setText(t.getName());
                tvTenant.setTextColor(getColor(R.color.text_primary));
                toggleTenantList();
            });
            llTenantList.addView(item);
        }
    }

    private void handleRegister() {
        String name = etName.getText().toString().trim();
        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();
        String confirm = etConfirmPassword.getText().toString();

        if (TextUtils.isEmpty(name) || TextUtils.isEmpty(username)
                || TextUtils.isEmpty(password) || TextUtils.isEmpty(confirm)) {
            toast(getString(R.string.register_fill_all));
            return;
        }
        if (TextUtils.isEmpty(selectedTenantId)) {
            toast(getString(R.string.register_select_org));
            return;
        }
        if (!password.equals(confirm)) {
            toast(getString(R.string.register_password_mismatch));
            return;
        }
        if (password.length() < 6) {
            toast(getString(R.string.register_password_short));
            return;
        }

        setLoading(true);
        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<User> resp =
                        api.register(username, password, name, selectedTenantId);
                runOnUiThread(() -> {
                    setLoading(false);
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.register_success)
                            .setMessage(R.string.register_to_login)
                            .setPositiveButton(R.string.ok, (d, w) -> finish())
                            .setCancelable(false)
                            .show();
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : getString(R.string.register_failed);
                String lower = msg.toLowerCase();
                if (lower.contains("already exists") || (lower.contains("用户名") && lower.contains("存在"))) {
                    msg = getString(R.string.register_username_exists);
                } else if (lower.contains("password") && lower.contains("at least")) {
                    msg = getString(R.string.register_password_short);
                } else if (lower.contains("tenant") && lower.contains("required")) {
                    msg = getString(R.string.register_select_org);
                }
                String finalMsg = msg;
                runOnUiThread(() -> {
                    setLoading(false);
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.register_failed)
                            .setMessage(finalMsg)
                            .setPositiveButton(R.string.ok, null)
                            .show();
                });
            }
        }).start();
    }

    private void setLoading(boolean loading) {
        btnRegister.setEnabled(!loading);
        btnRegister.setText(loading ? R.string.register_loading : R.string.register_button);
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
    }
}
