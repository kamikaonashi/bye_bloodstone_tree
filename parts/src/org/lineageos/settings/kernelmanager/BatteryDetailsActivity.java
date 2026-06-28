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

import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

import java.util.List;

public final class BatteryDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS = 1_500L;

    private LiveGraphView mCurrentGraph;
    private TextView mTxtHealth, mTxtCycles, mTxtCurrent, mTxtVoltage, mTxtCapacity;
    private TextView mTxtTotalPower, mTxtThermal;
    private LinearLayout mAppListContainer;

    @Override
    protected int getLayoutRes() { return R.layout.activity_battery_details; }

    @Override
    protected void onViewsReady(View root) {
        mCurrentGraph    = root.findViewById(R.id.battery_current_graph);
        mTxtHealth       = root.findViewById(R.id.txt_battery_health);
        mTxtCycles       = root.findViewById(R.id.txt_battery_cycles);
        mTxtCurrent      = root.findViewById(R.id.txt_battery_current);
        mTxtVoltage      = root.findViewById(R.id.txt_battery_voltage);
        mTxtCapacity     = root.findViewById(R.id.txt_battery_capacity);
        mTxtTotalPower   = root.findViewById(R.id.txt_battery_total_power);
        mTxtThermal      = root.findViewById(R.id.txt_battery_thermal);
        mAppListContainer = root.findViewById(R.id.battery_app_list_container);

        if (mCurrentGraph != null) {
            mCurrentGraph.setMaxScale(3_000L);
            mCurrentGraph.setGraphColor("#FFEB3B");
            mCurrentGraph.setUnit("mA");
            // "Current: X mA" text below already shows this value.
            mCurrentGraph.setShowLabel(false);
        }

        sBgExecutor.execute(() -> {
            float[] cached = KernelManagerUtils.getBatteryCurrentCache();
            postToUi(() -> {
                if (mCurrentGraph != null && cached.length > 0)
                    mCurrentGraph.setDataPoints(cached);
            });
        });
    }

    @Override
    protected void onBackgroundTick() {
        KernelManagerUtils.BatteryMetrics metrics = KernelManagerUtils.getBatteryMetrics();
        List<KernelManagerUtils.AppResourceProfile> apps =
                KernelManagerUtils.getAppResourceProfiles(this);

        float absoluteCurrent = (float) Math.abs(metrics.currentMa);
        double totalPowerMw = absoluteCurrent * metrics.voltageVolts;

        KernelManagerUtils.updateBatteryCurrentCache(absoluteCurrent);

        postToUi(() -> {
            if (mCurrentGraph != null) mCurrentGraph.updateValue(absoluteCurrent);

            if (mTxtHealth != null) {
                mTxtHealth.setText(String.format("Battery Health: %d%%  (%s)",
                        metrics.healthPct, healthLabel(metrics.healthPct)));
                mTxtHealth.setTextColor(healthColor(metrics.healthPct));
            }
            if (mTxtCycles != null)
                mTxtCycles.setText(String.format("Charge cycles: %d", metrics.cycleCount));

            if (mTxtCurrent != null) {
                // Use the kernel-reported status directly rather than inferring
                // direction from current_now's sign — that sign convention is
                // NOT standardized across vendor power_supply drivers (some
                // report negative while charging, others the opposite), which
                // is why this showed the inverse of reality. metrics.status
                // comes straight from /sys/class/power_supply/battery/status,
                // the same source the dashboard card already uses correctly.
                boolean isDischarging = "Discharging".equalsIgnoreCase(metrics.status);
                mTxtCurrent.setText(
                        String.format("Current: %.1f mA  (%s)", absoluteCurrent, metrics.status));
                mTxtCurrent.setTextColor(isDischarging ? 0xFFFF5252 : 0xFF00E676);
            }
            if (mTxtVoltage != null)
                mTxtVoltage.setText(String.format("Voltage: %.3f V", metrics.voltageVolts));

            if (mTxtCapacity != null)
                mTxtCapacity.setText(String.format("Capacity: %.0f / %.0f mAh",
                        metrics.realCapacityMah, metrics.designCapacityMah));

            if (mTxtTotalPower != null) {
                mTxtTotalPower.setText(String.format("Instantaneous draw: %.0f mW  (%.2f W)",
                        totalPowerMw, totalPowerMw / 1000.0));
                mTxtTotalPower.setTextColor(powerColor(totalPowerMw));
            }
            if (mTxtThermal != null) {
                mTxtThermal.setText(String.format("Battery temp: %.1f°C", metrics.tempC));
                mTxtThermal.setTextColor(tempColor(metrics.tempC));
            }

            renderAppDrainProfiles(apps, totalPowerMw);
        });

        scheduleNextTick(TICK_MS);
    }

    private void renderAppDrainProfiles(
            List<KernelManagerUtils.AppResourceProfile> apps, double totalPowerMw) {
        if (mAppListContainer == null) return;
        mAppListContainer.removeAllViews();

        for (KernelManagerUtils.AppResourceProfile app : apps) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_battery_app_row, mAppListContainer, false);

            TextView    tvName     = row.findViewById(R.id.batt_app_name);
            TextView    tvDrain    = row.findViewById(R.id.batt_app_drain);
            TextView    tvCategory = row.findViewById(R.id.batt_app_category);
            ProgressBar tvBar      = row.findViewById(R.id.batt_app_bar);

            if (tvName != null) {
                String display = app.processName;
                int lastDot = display.lastIndexOf('.');
                if (lastDot > 0 && lastDot < display.length() - 1)
                    display = display.substring(lastDot + 1);
                tvName.setText(display);
            }
            if (tvDrain != null) {
                tvDrain.setText(String.format("%.0f mW  (%.0f MB)",
                        app.estimatedDrainMw, app.ramUsedMb));
                tvDrain.setTextColor(drainColor(app.drainCategory));
            }
            if (tvCategory != null) {
                tvCategory.setText(app.drainCategory);
                tvCategory.setTextColor(drainColor(app.drainCategory));
            }
            if (tvBar != null && totalPowerMw > 0) {
                int pct = (int) Math.min(100, (app.estimatedDrainMw / totalPowerMw) * 100.0);
                tvBar.setMax(100);
                tvBar.setProgress(pct);
                tvBar.getProgressDrawable().setTint(drainColor(app.drainCategory));
            }

            mAppListContainer.addView(row);
        }
    }

    private static String healthLabel(int pct) {
        if (pct >= 90) return "Good";
        if (pct >= 75) return "Fair";
        if (pct >= 60) return "Degraded";
        return "Poor";
    }

    private static int healthColor(int pct) {
        if (pct >= 90) return 0xFF00E676;
        if (pct >= 75) return 0xFF69F0AE;
        if (pct >= 60) return 0xFFFF9100;
        return 0xFFFF5252;
    }

    private static int powerColor(double mw) {
        if (mw < 500)  return 0xFF00E676;
        if (mw < 2000) return 0xFFFF9100;
        return 0xFFFF5252;
    }

    private static int tempColor(float c) {
        if (c < 35) return 0xFF69F0AE;
        if (c < 45) return 0xFFFF9100;
        return 0xFFFF5252;
    }

    private static int drainColor(String category) {
        switch (category) {
            case "Heavy":    return 0xFFFF5252;
            case "Moderate": return 0xFFFF9100;
            case "Light":    return 0xFFFFEB3B;
            default:         return 0xFF69F0AE;
        }
    }
}
