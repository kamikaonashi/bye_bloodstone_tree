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
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

import java.util.List;

public final class RamDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS = 3_000L;

    private LiveGraphView mGraph;
    private TextView      mTxtUsage, mTxtZram;
    private LinearLayout  mListContainer;
    private long          mMemTotal;

    @Override protected int getLayoutRes() { return R.layout.activity_ram_details; }

    @Override
    protected void onViewsReady(View root) {
        mGraph         = root.findViewById(R.id.ram_detail_graph);
        mTxtUsage      = root.findViewById(R.id.txt_ram_usage);
        mTxtZram       = root.findViewById(R.id.txt_zram_info);
        mListContainer = root.findViewById(R.id.ram_process_list_container);

        if (mGraph != null) {
            mGraph.setGraphColor("#00B0FF");
            mGraph.setUnit("GB");
            // "Used: X.XX GB / X.XX GB" text below already shows this value.
            mGraph.setShowLabel(false);
        }

        sBgExecutor.execute(() -> {
            float[] cached = KernelManagerUtils.getRamCache();
            postToUi(() -> {
                if (mGraph != null && cached.length > 0) mGraph.setDataPoints(cached);
            });
        });

        sBgExecutor.execute(() -> {
            mMemTotal = KernelManagerUtils.getMemInfo()[0];
            postToUi(() -> { if (mGraph != null) mGraph.setMaxScale(mMemTotal); });
        });
    }

    @Override
    protected void onBackgroundTick() {
        long[] mem  = KernelManagerUtils.getMemInfo();
        String zram = KernelManagerUtils.getZramMetrics();
        List<KernelManagerUtils.AppMemoryInfo> apps =
                KernelManagerUtils.getRunningAppsByMemory(this);

        KernelManagerUtils.updateRamCache(mem[1]);

        postToUi(() -> {
            if (mGraph    != null) mGraph.updateValue(mem[1]);
            if (mTxtUsage != null)
                mTxtUsage.setText(String.format("Used: %.2f GB / %.2f GB",
                        mem[1] / 1_048_576.0, mem[0] / 1_048_576.0));
            if (mTxtZram  != null) mTxtZram.setText(zram);
            renderAppList(apps);
        });

        scheduleNextTick(TICK_MS);
    }

    private void renderAppList(List<KernelManagerUtils.AppMemoryInfo> apps) {
        if (mListContainer == null) return;
        mListContainer.removeAllViews();
        for (KernelManagerUtils.AppMemoryInfo app : apps) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_metric_row, mListContainer, false);
            TextView name = row.findViewById(R.id.metric_name);
            TextView val  = row.findViewById(R.id.metric_value);
            if (name != null) name.setText(app.packageName);
            if (val  != null) {
                val.setText(app.memoryMb >= 1024
                        ? String.format("%.2f GB", app.memoryMb / 1024.0)
                        : String.format("%.0f MB", app.memoryMb));
                val.setTextColor(getColor(android.R.color.holo_blue_light));
            }
            mListContainer.addView(row);
        }
    }
}
