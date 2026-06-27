package com.fhgnet.patientapp.ui.profile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.data.model.ApiResponse;
import com.fhgnet.patientapp.data.model.User;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.util.AvatarUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 编辑资料
 */
public class EditProfileActivity extends BaseActivity {

    private ImageView ivAvatar;
    private EditText etNickname, etAge, etPhone, etMedicalHistory;
    private EditText etGender;
    private LinearLayout btnSave;

    private String avatarUrl = "";
    private boolean saving = false;
    private boolean uploading = false;

    private ActivityResultLauncher<Intent> imagePickerLauncher;

    public static void start(Context context) {
        Intent intent = new Intent(context, EditProfileActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit_profile);
        setupToolbar(R.string.edit_title, true);

        ivAvatar = findViewById(R.id.ivAvatar);
        etNickname = findViewById(R.id.etNickname);
        etAge = findViewById(R.id.etAge);
        etPhone = findViewById(R.id.etPhone);
        etMedicalHistory = findViewById(R.id.etMedicalHistory);
        etGender = findViewById(R.id.etGender);
        btnSave = findViewById(R.id.btnSave);

        // 加载当前用户信息
        User user = auth.getCurrentUser();
        if (user != null) {
            etNickname.setText(user.getRealName() != null ? user.getRealName() : user.getName());
            avatarUrl = user.getAvatarUrl() != null ? user.getAvatarUrl() : "";
            if (user.getAge() != null) etAge.setText(String.valueOf(user.getAge()));
            if (user.getPhone() != null) etPhone.setText(user.getPhone());
            if (user.getMedicalHistory() != null) etMedicalHistory.setText(user.getMedicalHistory());
            if (user.getGender() != null) {
                etGender.setText(user.getGender());
            }
            loadAvatar();
        }

        ivAvatar.setOnClickListener(v -> pickImage());
        btnSave.setOnClickListener(v -> handleSave());

        // 注册图片选择回调
        imagePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            uploadAvatar(uri);
                        }
                    }
                });
    }

    private void loadAvatar() {
        String url = AvatarUtils.getFullAvatarUrl(avatarUrl);
        if (url != null && !url.isEmpty()) {
            Glide.with(this)
                    .load(url)
                    .placeholder(R.drawable.ic_default_avatar)
                    .error(R.drawable.ic_default_avatar)
                    .circleCrop()
                    .into(ivAvatar);
        } else {
            ivAvatar.setImageResource(R.drawable.ic_default_avatar);
        }
    }

    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            imagePickerLauncher.launch(Intent.createChooser(intent, "选择头像"));
        } catch (Exception e) {
            toast(getString(R.string.edit_pick_failed));
        }
    }

    private void uploadAvatar(Uri uri) {
        if (uploading) return;
        uploading = true;
        new Thread(() -> {
            File file = null;
            try {
                file = uriToFile(uri);
                if (file == null) {
                    runOnUi(() -> toast(getString(R.string.edit_pick_failed)));
                    return;
                }
                ApiResponse<User> res = api.uploadAvatar(file, "image/jpeg");
                if (res.getData() != null) {
                    avatarUrl = res.getData().getAvatarUrl();
                    User user = auth.getCurrentUser();
                    if (user != null) {
                        user.setAvatarUrl(avatarUrl);
                        auth.updateUser(user);
                    }
                    runOnUi(() -> {
                        loadAvatar();
                        toast(getString(R.string.edit_avatar_success));
                    });
                } else {
                    runOnUi(() -> toast(getString(R.string.edit_avatar_failed)));
                }
            } catch (Exception e) {
                runOnUi(() -> toast(getString(R.string.edit_avatar_failed)));
            } finally {
                uploading = false;
                if (file != null) file.delete();
            }
        }).start();
    }

    private File uriToFile(Uri uri) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) return null;
            File temp = File.createTempFile("avatar_", ".jpg", getCacheDir());
            FileOutputStream fos = new FileOutputStream(temp);
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) fos.write(buf, 0, n);
            fos.close();
            is.close();
            return temp;
        } catch (Exception e) {
            return null;
        }
    }

    private void handleSave() {
        if (saving) return;
        String name = etNickname.getText().toString().trim();
        if (TextUtils.isEmpty(name)) {
            toast(getString(R.string.edit_input_nickname));
            return;
        }

        String gender = etGender.getText().toString().trim();
        String ageStr = etAge.getText().toString().trim();
        Integer age = null;
        if (!ageStr.isEmpty()) {
            try { age = Integer.parseInt(ageStr); } catch (NumberFormatException ignored) {}
        }
        String phone = etPhone.getText().toString().trim();
        String medicalHistory = etMedicalHistory.getText().toString().trim();

        saving = true;
        setSaveButtonLoading(true);
        final String finalGender = gender;
        final Integer finalAge = age;
        final String finalPhone = phone;
        final String finalMedicalHistory = medicalHistory;
        new Thread(() -> {
            try {
                ApiResponse<User> res = api.updateProfile(name, avatarUrl, finalGender, finalAge, finalPhone, finalMedicalHistory);
                if (res.getData() != null) {
                    User user = auth.getCurrentUser();
                    if (user != null) {
                        user.setRealName(res.getData().getRealName());
                        user.setAvatarUrl(res.getData().getAvatarUrl());
                        user.setGender(res.getData().getGender());
                        user.setAge(res.getData().getAge());
                        user.setPhone(res.getData().getPhone());
                        user.setMedicalHistory(res.getData().getMedicalHistory());
                        auth.updateUser(user);
                    }
                    runOnUi(() -> {
                        saving = false;
                        setSaveButtonLoading(false);
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.edit_success)
                                .setMessage(R.string.edit_updated)
                                .setPositiveButton(R.string.ok, (d, w) -> finish())
                                .setCancelable(false)
                                .show();
                    });
                } else {
                    runOnUi(() -> {
                        saving = false;
                        setSaveButtonLoading(false);
                        toast(getString(R.string.edit_save_failed));
                    });
                }
            } catch (Exception e) {
                runOnUi(() -> {
                    saving = false;
                    setSaveButtonLoading(false);
                    toast(getString(R.string.edit_save_failed));
                });
            }
        }).start();
    }

    private void setSaveButtonLoading(boolean loading) {
        TextView tv = btnSave.findViewById(R.id.tvSave);
        if (loading) {
            tv.setText(R.string.loading);
            btnSave.setEnabled(false);
            btnSave.setAlpha(0.6f);
        } else {
            tv.setText(R.string.edit_save);
            btnSave.setEnabled(true);
            btnSave.setAlpha(1.0f);
        }
    }
}
