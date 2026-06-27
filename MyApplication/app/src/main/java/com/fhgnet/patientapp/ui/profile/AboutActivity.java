package com.fhgnet.patientapp.ui.profile;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.ui.base.BaseActivity;

/**
 * 关于我们
 */
public class AboutActivity extends BaseActivity {

    public static void start(Context context) {
        Intent intent = new Intent(context, AboutActivity.class);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        setupToolbar(R.string.profile_about, true);

        LinearLayout btnPrivacy = findViewById(R.id.btnPrivacy);
        LinearLayout btnTerms = findViewById(R.id.btnTerms);

        btnPrivacy.setOnClickListener(v -> openUrl("https://example.com/privacy"));
        btnTerms.setOnClickListener(v -> openUrl("https://example.com/terms"));
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }
}
