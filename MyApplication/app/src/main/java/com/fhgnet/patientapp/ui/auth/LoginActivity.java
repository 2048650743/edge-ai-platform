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
import android.widget.ProgressBar;

import androidx.appcompat.app.AlertDialog;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.LoginResponse;
import com.fhgnet.patientapp.data.model.User;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.ui.main.MainActivity;

/**
 * 登录页
 */
public class LoginActivity extends BaseActivity {

    private EditText etUsername;
    private EditText etPassword;
    private ImageView ivTogglePassword;
    private Button btnLogin;
    private ProgressBar progressBar;

    private boolean passwordVisible = false;

    public static void start(Context context) {
        Intent intent = new Intent(context, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 如果已登录，直接跳转到主页
        if (auth.isLoggedIn()) {
            MainActivity.start(this);
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        ivTogglePassword = findViewById(R.id.ivTogglePassword);
        btnLogin = findViewById(R.id.btnLogin);
        progressBar = findViewById(R.id.progressBar);

        ivTogglePassword.setOnClickListener(v -> togglePasswordVisibility());
        btnLogin.setOnClickListener(v -> handleLogin());
    }

    private void togglePasswordVisibility() {
        passwordVisible = !passwordVisible;
        if (passwordVisible) {
            etPassword.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
            ivTogglePassword.setImageResource(R.drawable.ic_visibility);
        } else {
            etPassword.setTransformationMethod(PasswordTransformationMethod.getInstance());
            ivTogglePassword.setImageResource(R.drawable.ic_visibility_off);
        }
        etPassword.setSelection(etPassword.getText().length());
    }

    private void handleLogin() {
        String username = etUsername.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(password)) {
            toast(getString(R.string.login_prompt));
            return;
        }

        setLoading(true);

        new Thread(() -> {
            try {
                com.fhgnet.patientapp.data.model.ApiResponse<LoginResponse> resp = api.login(username, password);
                LoginResponse data = resp.getData();
                if (data != null && data.getToken() != null) {
                    User user = new User();
                    user.setId(data.getUsername() != null ? data.getUsername() : username);
                    user.setUsername(data.getUsername() != null ? data.getUsername() : username);
                    user.setName(data.getRealName() != null ? data.getRealName() : username);
                    user.setRealName(data.getRealName());
                    user.setAvatarUrl(data.getAvatarUrl());
                    user.setRole(data.getRole() != null ? data.getRole() : "PATIENT");
                    user.setTenantId(data.getTenantId());
                    user.setRoles(data.getRoles());
                    user.setPermissions(data.getPermissions());
                    user.setPatientId(data.getPatientId() != null ? data.getPatientId() : username);
                    user.setGender(data.getGender());
                    user.setAge(data.getAge());
                    user.setPhone(data.getPhone());
                    user.setMedicalHistory(data.getMedicalHistory());

                    final User finalUser = user;
                    runOnUiThread(() -> {
                        auth.saveLogin(data.getToken(), data.getRefreshToken(), finalUser);
                        MainActivity.start(LoginActivity.this);
                        finish();
                    });
                } else {
                    runOnUiThread(() -> showError(getString(R.string.login_response_error)));
                }
            } catch (Exception e) {
                runOnUiThread(() -> showError(e.getMessage() != null ? e.getMessage()
                        : getString(R.string.login_failed)));
            } finally {
                runOnUiThread(() -> setLoading(false));
            }
        }).start();
    }

    private void setLoading(boolean loading) {
        btnLogin.setEnabled(!loading);
        btnLogin.setText(loading ? R.string.login_loading : R.string.login_button);
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.login_failed)
                .setMessage(message)
                .setPositiveButton(R.string.ok, null)
                .show();
    }
}
