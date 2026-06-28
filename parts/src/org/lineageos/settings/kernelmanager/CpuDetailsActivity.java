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
import android.widget.GridLayout;
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

public final class CpuDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS         = 1_000L;
    private static final int  GOLD_CORE_START = 6;

    private int            mCpuCount;
    private LiveGraphView[] mGraphs;
    private TextView[]      mLabels;
    private TextView        mTxtSoc, mTxtCache, mTxtThermal;

    @Override
    protected int getLayoutRes() { return R.layout.activity_cpu_details; }

    @Override
    protected void onViewsReady(View root) {
        mTxtSoc     = root.findViewById(R.id.txt_soc_info);
        mTxtCache   = root.findViewById(R.id.txt_cache_info);
        mTxtThermal = root.findViewById(R.id.txt_thermal_metrics);

        mCpuCount = KernelManagerUtils.getCpuCount();
        mGraphs   = new LiveGraphView[mCpuCount];
        mLabels   = new TextView[mCpuCount];

        if (mTxtSoc   != null) mTxtSoc.setText("SoC: " + KernelManagerUtils.getSoCName());
        if (mTxtCache != null) mTxtCache.setText(KernelManagerUtils.getCpuCacheInfo());

        GridLayout grid = root.findViewById(R.id.cpu_graph_grid);
        if (grid == null) return;

        for (int i = 0; i < mCpuCount; i++) {
            View card = LayoutInflater.from(this)
                    .inflate(R.layout.item_core_graph, grid, false);
            mGraphs[i] = card.findViewById(R.id.core_graph_view);
            mLabels[i] = card.findViewById(R.id.core_label_text);
            if (mGraphs[i] != null) {
                mGraphs[i].setGraphColor(i >= GOLD_CORE_START ? "#00B0FF" : "#00E676");
                mGraphs[i].setUnit("GHz");
                // Detail screen — the "Core N: XXX MHz" text label right below
                // each graph already shows this value, so the graph's own
                // corner chip would just be a redundant second number.
                mGraphs[i].setShowLabel(false);
            }
            grid.addView(card);
        }

        sBgExecutor.execute(() -> {
            for (int i = 0; i < mCpuCount; i++) {
                final int core = i;
                long[] cached = KernelManagerUtils.getCpuCache(core);
                if (cached.length > 0) {
                    float[] floatData = new float[cached.length];
                    for (int j = 0; j < cached.length; j++) floatData[j] = (float) cached[j];
                    postToUi(() -> {
                        if (mGraphs[core] != null) mGraphs[core].setDataPoints(floatData);
                    });
                }
            }
        });

        sBgExecutor.execute(() -> {
            long[] maxFreqs = new long[mCpuCount];
            for (int i = 0; i < mCpuCount; i++) maxFreqs[i] = KernelManagerUtils.getCpuMaxFreq(i);
            postToUi(() -> {
                for (int i = 0; i < mCpuCount; i++) {
                    if (mGraphs[i] != null) mGraphs[i].setMaxScale(maxFreqs[i]);
                }
            });
        });
    }

    @Override
    protected void onBackgroundTick() {
        long[] freqs = new long[mCpuCount];
        for (int i = 0; i < mCpuCount; i++) freqs[i] = KernelManagerUtils.getCpuFreq(i);
        String temp = KernelManagerUtils.getCpuTemperature();

        postToUi(() -> {
            for (int i = 0; i < mCpuCount; i++) {
                if (mGraphs[i] != null) mGraphs[i].updateValue(freqs[i]);
                if (mLabels[i] != null)
                    mLabels[i].setText(String.format("Core %d: %.0f MHz", i, freqs[i] / 1000f));
            }
            if (mTxtThermal != null) mTxtThermal.setText("CPU Temp: " + temp);
        });

        scheduleNextTick(TICK_MS);
    }
}
