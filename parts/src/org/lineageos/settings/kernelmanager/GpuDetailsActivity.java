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

import android.view.View;
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

public final class GpuDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS = 1_000L;

    private LiveGraphView mGraph;
    private TextView mTxtModel, mTxtGov, mTxtFreq, mTxtLoad, mTxtTable;
    private TextView mTxtThermal, mTxtResets, mTxtPowerLevel;

    @Override
    protected int getLayoutRes() { return R.layout.activity_gpu_details; }

    @Override
    protected void onViewsReady(View root) {
        mGraph         = root.findViewById(R.id.gpu_graph_view);
        mTxtModel      = root.findViewById(R.id.txt_gpu_model);
        mTxtGov        = root.findViewById(R.id.txt_gpu_governor);
        mTxtFreq       = root.findViewById(R.id.txt_gpu_freq);
        mTxtLoad       = root.findViewById(R.id.txt_gpu_load);
        mTxtTable      = root.findViewById(R.id.txt_gpu_freq_table);
        mTxtThermal    = root.findViewById(R.id.txt_gpu_thermal);
        mTxtResets     = root.findViewById(R.id.txt_gpu_resets);
        mTxtPowerLevel = root.findViewById(R.id.txt_gpu_pwrlevel);

        if (mTxtModel != null) mTxtModel.setText("Model: " + KernelManagerUtils.getGpuModel());
        if (mTxtTable != null) mTxtTable.setText("Available Frequencies:\n" + KernelManagerUtils.getGpuFreqTable());

        if (mGraph != null) {
            mGraph.setGraphColor("#D500F9");
            mGraph.setUnit("MHz");
            // "Current Clock: XXX MHz" text below already shows this value.
            mGraph.setShowLabel(false);
        }

        sBgExecutor.execute(() -> {
            long maxGpu = KernelManagerUtils.getGpuMaxFreq();
            postToUi(() -> { if (mGraph != null) mGraph.setMaxScale(maxGpu); });
        });

        sBgExecutor.execute(() -> {
            long[] cached = KernelManagerUtils.getGpuCache();
            if (cached.length > 0) {
                float[] floatData = new float[cached.length];
                for (int i = 0; i < cached.length; i++) floatData[i] = (float) cached[i];
                postToUi(() -> { if (mGraph != null) mGraph.setDataPoints(floatData); });
            }
        });
    }

    @Override
    protected void onBackgroundTick() {
        long   freq     = KernelManagerUtils.getGpuFreq();
        int    load     = KernelManagerUtils.getGpuBusyPercentage();
        String gov      = KernelManagerUtils.getCurrentGpuGovernor();
        String thermal  = KernelManagerUtils.getGpuTemperature();
        int    resets   = KernelManagerUtils.getGpuResetCount();
        String pwrLevel = KernelManagerUtils.getGpuPowerLevelInfo();

        KernelManagerUtils.updateGpuCache(freq);

        postToUi(() -> {
            if (mGraph        != null) mGraph.updateValue(freq);
            if (mTxtFreq      != null) mTxtFreq.setText(String.format("Current Clock: %.0f MHz", freq / 1_000_000f));
            if (mTxtLoad      != null) mTxtLoad.setText(String.format("GPU Load: %d%%", load));
            if (mTxtGov       != null) mTxtGov.setText("Governor: " + gov);
            if (mTxtThermal   != null) mTxtThermal.setText("GPU Thermal: " + thermal);
            if (mTxtPowerLevel != null) mTxtPowerLevel.setText("Power Profile: " + pwrLevel);
            if (mTxtResets    != null) {
                mTxtResets.setText("Hardware Recoveries: " + resets);
                if (resets > 0) mTxtResets.setTextColor(getColor(android.R.color.holo_red_light));
            }
        });

        scheduleNextTick(TICK_MS);
    }
}
