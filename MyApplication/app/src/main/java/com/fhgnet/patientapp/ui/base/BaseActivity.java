package com.fhgnet.patientapp.ui.base;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.fhgnet.patientapp.PatientApp;
import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.api.ApiService;
import com.fhgnet.patientapp.data.api.AuthManager;

/**
 * Activity 基类
 */
public abstract class BaseActivity extends AppCompatActivity {

    protected PatientApp app;
    protected ApiService api;
    protected AuthManager auth;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = (PatientApp) getApplication();
        api = app.getApiService();
        auth = app.getAuthManager();
    }

    protected void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    protected void toastLong(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    /** 在主线程执行 Runnable */
    protected void runOnUi(Runnable r) {
        runOnUiThread(r);
    }

    /** 检查登录状态，未登录跳转登录页 */
    protected boolean requireLogin() {
        if (!auth.isLoggedIn()) {
            com.fhgnet.patientapp.ui.auth.LoginActivity.start(this);
            finish();
            return false;
        }
        return true;
    }

    /** 配置 Toolbar，设置标题和返回按钮 */
    protected void setupToolbar(@StringRes int titleRes, boolean showBack) {
        Toolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar == null) return;
        toolbar.setTitle(titleRes);
        setSupportActionBar(toolbar);
        if (showBack && getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
            toolbar.setNavigationOnClickListener(v -> onBackPressed());
        }
    }

    /** 配置 Toolbar，设置标题和返回按钮 */
    protected void setupToolbar(String title, boolean showBack) {
        Toolbar toolbar = findViewById(R.id.toolbar);
        if (toolbar == null) return;
        toolbar.setTitle(title);
        setSupportActionBar(toolbar);
        if (showBack && getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
            toolbar.setNavigationOnClickListener(v -> onBackPressed());
        }
    }
}

