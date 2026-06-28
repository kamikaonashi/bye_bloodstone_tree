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

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.lineageos.settings.R;

import java.util.List;

/**
 * Reads /sys/class/wakeup/wakeupN/* — the debugfs-free wakeup-source
 * class — to show which subsystems have kept the device from suspending,
 * and for how long since boot. This works without CONFIG_DEBUG_FS or
 * /sys/kernel/debug/wakeup_sources, both of which are commonly locked down
 * or absent on production kernels.
 *
 * Refreshed on a slow interval (10s) since wakeup source stats accumulate
 * gradually and don't need the 1s cadence used elsewhere in this app.
 */
public final class WakeLockDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS = 10_000L;

    private TextView     mTxtUptime;
    private TextView     mTxtEmpty;
    private LinearLayout mListContainer;

    @Override
    protected int getLayoutRes() { return R.layout.activity_wakelock_details; }

    @Override
    protected void onViewsReady(View root) {
        mTxtUptime     = root.findViewById(R.id.txt_uptime);
        mTxtEmpty      = root.findViewById(R.id.txt_wakeup_empty);
        mListContainer = root.findViewById(R.id.wakeup_list_container);
    }

    @Override
    protected void onBackgroundTick() {
        long uptimeMs = KernelManagerUtils.getUptimeMs();
        List<KernelManagerUtils.WakeupSourceInfo> sources = KernelManagerUtils.getWakeupSources();

        postToUi(() -> {
            if (mTxtUptime != null) {
                mTxtUptime.setText("Uptime: " + formatDuration(uptimeMs));
            }
            renderSources(sources, uptimeMs);
        });

        scheduleNextTick(TICK_MS);
    }

    private void renderSources(List<KernelManagerUtils.WakeupSourceInfo> sources, long uptimeMs) {
        if (mListContainer == null) return;
        mListContainer.removeAllViews();

        if (sources.isEmpty()) {
            if (mTxtEmpty != null) mTxtEmpty.setVisibility(View.VISIBLE);
            return;
        }
        if (mTxtEmpty != null) mTxtEmpty.setVisibility(View.GONE);

        for (KernelManagerUtils.WakeupSourceInfo src : sources) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_wakeup_row, mListContainer, false);

            TextView    tvName    = row.findViewById(R.id.wakeup_name);
            TextView    tvTime    = row.findViewById(R.id.wakeup_total_time);
            ProgressBar bar       = row.findViewById(R.id.wakeup_progress);
            TextView    tvDetail  = row.findViewById(R.id.wakeup_detail);

            int pct = uptimeMs > 0
                    ? (int) Math.min(100, (src.totalTimeMs * 100L) / uptimeMs)
                    : 0;

            if (tvName != null) tvName.setText(src.name);

            if (tvTime != null) {
                tvTime.setText(formatDuration(src.totalTimeMs));
                tvTime.setTextColor(severityColor(pct));
            }

            if (bar != null) {
                bar.setMax(100);
                bar.setProgress(pct);
                bar.getProgressDrawable().setTint(severityColor(pct));
            }

            if (tvDetail != null) {
                tvDetail.setText(String.format("%d%% of uptime  ·  %d wakes  ·  %d activations  ·  longest %s",
                        pct, src.wakeupCount, src.activeCount, formatDuration(src.maxTimeMs)));
            }

            mListContainer.addView(row);
        }
    }

    /** Duration formatter: "2h 14m" / "14m 32s" / "32s" depending on scale. */
    private static String formatDuration(long ms) {
        long totalSeconds = ms / 1000;
        long hours   = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        if (hours > 0)   return String.format("%dh %dm", hours, minutes);
        if (minutes > 0) return String.format("%dm %ds", minutes, seconds);
        return seconds + "s";
    }

    private static int severityColor(int pct) {
        if (pct >= 20) return Color.parseColor("#FF5252"); // heavy — worth investigating
        if (pct >= 5)  return Color.parseColor("#FF9100"); // moderate
        return Color.parseColor("#00E676");                // light, normal
    }
}
