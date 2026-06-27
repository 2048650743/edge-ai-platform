package com.fhgnet.patientapp.ui.main;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import com.fhgnet.patientapp.R;
import com.fhgnet.patientapp.ui.base.BaseActivity;
import com.fhgnet.patientapp.ui.care.CareFragment;
import com.fhgnet.patientapp.ui.collection.CollectionFragment;
import com.fhgnet.patientapp.ui.health.HealthFragment;
import com.fhgnet.patientapp.ui.profile.ProfileFragment;
import com.google.android.material.bottomnavigation.BottomNavigationView;

/**
 * 主页：底部导航 + 4 个 Tab
 */
public class MainActivity extends BaseActivity {

    private final HealthFragment healthFragment = new HealthFragment();
    private final CollectionFragment collectionFragment = new CollectionFragment();
    private final CareFragment careFragment = new CareFragment();
    private final ProfileFragment profileFragment = new ProfileFragment();

    private Fragment activeFragment = healthFragment;

    public static void start(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (!requireLogin()) return;

        // AI 医生浮动按钮
        findViewById(R.id.btnAiDoctor).setOnClickListener(v ->
                com.fhgnet.patientapp.ui.chat.AiChatActivity.start(this));

        BottomNavigationView bottomNav = findViewById(R.id.bottomNav);

        // 注册所有 Fragment
        getSupportFragmentManager().beginTransaction()
                .add(R.id.fragmentContainer, profileFragment, "profile").hide(profileFragment)
                .add(R.id.fragmentContainer, careFragment, "care").hide(careFragment)
                .add(R.id.fragmentContainer, collectionFragment, "collection").hide(collectionFragment)
                .add(R.id.fragmentContainer, healthFragment, "health")
                .commitNow();

        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            Fragment target;
            if (id == R.id.nav_health) target = healthFragment;
            else if (id == R.id.nav_collection) target = collectionFragment;
            else if (id == R.id.nav_care) target = careFragment;
            else target = profileFragment;

            if (target == activeFragment) return true;
            getSupportFragmentManager().beginTransaction()
                    .hide(activeFragment)
                    .show(target)
                    .commit();
            activeFragment = target;
            return true;
        });
    }
}
