/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MenuItem;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import org.lineageos.settings.R;

public final class GamingOverlayActivity extends CollapsingToolbarBaseActivity {

    private static final int OVERLAY_REQ_CODE = 1337;

    private Switch   mToggleSwitch;
    private TextView mBtnPowersave, mBtnNormal, mBtnPerformance;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gaming_overlay);

        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        mToggleSwitch   = findViewById(R.id.overlay_master_switch);
        mBtnPowersave   = findViewById(R.id.gov_btn_powersave);
        mBtnNormal      = findViewById(R.id.gov_btn_schedutil);
        mBtnPerformance = findViewById(R.id.gov_btn_performance);

        mToggleSwitch.setChecked(OverlayService.isRunning());
        mToggleSwitch.setOnCheckedChangeListener((btn, isChecked) -> {
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    mToggleSwitch.setChecked(false);
                    startActivityForResult(
                            new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())),
                            OVERLAY_REQ_CODE);
                } else {
                    startService(new Intent(this, OverlayService.class));
                }
            } else {
                stopService(new Intent(this, OverlayService.class));
            }
        });

        if (mBtnPowersave   != null) mBtnPowersave.setOnClickListener(v   -> applyProfile("powersave"));
        if (mBtnNormal      != null) mBtnNormal.setOnClickListener(v      -> applyProfile("schedutil"));
        if (mBtnPerformance != null) mBtnPerformance.setOnClickListener(v -> applyProfile("performance"));

        BaseMetricActivity.sBgExecutor.execute(() -> {
            String cur = KernelManagerUtils.getCurrentCpuGovernor();
            runOnUiThread(() -> highlightActiveButton(cur));
        });
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { onBackPressed(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private void applyProfile(String profile) {
        BaseMetricActivity.sBgExecutor.execute(() -> {
            boolean ok = KernelManagerUtils.applyGovernorProfile(profile);
            if (ok) {
                KernelManagerPrefs.setCpuGovernor(this, profile);
                String gpuProfile = "performance".equals(profile) ? "performance"
                        : "powersave".equals(profile) ? "powersave" : "msm-adreno-tz";
                KernelManagerPrefs.setGpuGovernor(this, gpuProfile);
            }
            runOnUiThread(() -> {
                if (ok) {
                    Toast.makeText(this, "Profile: " + profileLabel(profile),
                            Toast.LENGTH_SHORT).show();
                    highlightActiveButton(profile);
                } else {
                    Toast.makeText(this, "Failed to apply: " + profile,
                            Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private static String profileLabel(String profile) {
        switch (profile) {
            case "powersave":   return "Powersave  (CPU powersave / GPU powersave)";
            case "performance": return "Performance  (CPU performance / GPU performance)";
            default:            return "Normal  (CPU schedutil / GPU msm-adreno-tz)";
        }
    }

    private void highlightActiveButton(String activeGovernor) {
        String active = activeGovernor;
        if ("msm-adreno-tz".equals(active)) active = "schedutil";

        setPillSelected(mBtnPowersave,   "powersave".equals(active));
        setPillSelected(mBtnNormal,      "schedutil".equals(active));
        setPillSelected(mBtnPerformance, "performance".equals(active));
    }

    private void setPillSelected(TextView pill, boolean selected) {
        if (pill == null) return;
        pill.setBackgroundResource(selected
                ? R.drawable.pill_button_selected
                : R.drawable.pill_button_unselected);
        pill.setTextColor(selected ? 0xFFFFFFFF : getColor(android.R.color.system_neutral1_700));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == OVERLAY_REQ_CODE) {
            if (Settings.canDrawOverlays(this)) {
                mToggleSwitch.setChecked(true);
                startService(new Intent(this, OverlayService.class));
            } else {
                Toast.makeText(this,
                        "Overlay permission denied — HUD cannot be shown",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }
}
