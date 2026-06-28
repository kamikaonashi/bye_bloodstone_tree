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

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.lineageos.settings.R;

/**
 * Floating gaming HUD. Shows CPU/GPU temperature, RAM usage, and battery
 * percentage in a compact bar; tapping expands to add CPU/GPU frequency and
 * a fuller RAM readout, plus governor quick-switch pills and RAM Boost.
 *
 * FPS/1% low tracking was removed entirely — the schedstat-based
 * RenderThread activation counting approach never produced reliable frame
 * numbers across different games, so rather than ship a broken readout it's
 * dropped. If frame timing is wanted again later, the correct approach on a
 * non-rooted system app is almost certainly SurfaceFlinger's own frame
 * statistics API rather than a proc-based heuristic.
 */
public final class OverlayService extends Service {

    private static final long TICK_MS = 1_000L;

    // CPU cluster representative core IDs — cores sharing a cpufreq policy
    // run at the same frequency, so reading one core per cluster is exact,
    // not an approximation (same assumption CPU_POLICIES uses elsewhere).
    private static final int CPU_CORE_LITTLE = 0;
    private static final int CPU_CORE_BIG    = 6;

    private static volatile boolean sIsRunning = false;

    public static boolean isRunning() { return sIsRunning; }

    // Compact bar
    private TextView mTxtCpuTemp, mTxtGpuTemp, mTxtRam, mTxtBattery;

    // Expanded panel
    private TextView mTxtCpuTempExp, mTxtCpuFreqExp, mTxtGpuTempExp, mTxtGpuFreqExp;
    private TextView mTxtRamExp, mTxtBatteryExp;
    private View     mGovPowersave, mGovSchedutil, mGovPerformance;
    private TextView mBtnRamBoost;

    private LinearLayout mCompact, mExpanded;
    private boolean      mIsExpanded = false;

    private WindowManager              mWindowManager;
    private View                       mOverlayView;
    private WindowManager.LayoutParams mParams;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final Runnable mUpdateRunnable = new Runnable() {
        @Override
        public void run() {
            BaseMetricActivity.sBgExecutor.execute(() -> {
                final String cpuTemp = KernelManagerUtils.getCpuTemperature();
                final String gpuTemp = KernelManagerUtils.getGpuTemperature();
                final long cpuFreqLittle = KernelManagerUtils.getCpuFreq(CPU_CORE_LITTLE);
                final long cpuFreqBig    = KernelManagerUtils.getCpuFreq(CPU_CORE_BIG);
                final long gpuFreq       = KernelManagerUtils.getGpuFreq();
                final long[] mem         = KernelManagerUtils.getMemInfo();
                final int battery        = KernelManagerUtils.getBatteryPercentage();

                final int ramPercent = mem[0] > 0 ? (int) (mem[1] * 100L / mem[0]) : 0;
                final String ramCompact  = ramPercent + "%";
                final String ramExpanded = String.format("%.1f/%.1f GB (%d%%)",
                        mem[1] / 1_048_576.0, mem[0] / 1_048_576.0, ramPercent);
                final String cpuFreqExpanded = String.format("%.2f/%.2f GHz",
                        cpuFreqLittle / 1_000_000.0, cpuFreqBig / 1_000_000.0);
                final String gpuFreqExpanded = String.format("%.0f MHz", gpuFreq / 1_000_000.0);

                mHandler.post(() -> {
                    if (mTxtCpuTemp != null) mTxtCpuTemp.setText(cpuTemp);
                    if (mTxtGpuTemp != null) mTxtGpuTemp.setText(gpuTemp);
                    if (mTxtRam     != null) mTxtRam.setText(ramCompact);
                    if (mTxtBattery != null) mTxtBattery.setText(battery + "%");

                    if (mTxtCpuTempExp != null) mTxtCpuTempExp.setText(cpuTemp);
                    if (mTxtCpuFreqExp != null) mTxtCpuFreqExp.setText(cpuFreqExpanded);
                    if (mTxtGpuTempExp != null) mTxtGpuTempExp.setText(gpuTemp);
                    if (mTxtGpuFreqExp != null) mTxtGpuFreqExp.setText(gpuFreqExpanded);
                    if (mTxtRamExp     != null) mTxtRamExp.setText(ramExpanded);
                    if (mTxtBatteryExp != null) mTxtBatteryExp.setText(battery + "%");

                    mHandler.postDelayed(mUpdateRunnable, TICK_MS);
                });
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        sIsRunning = true;

        mWindowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (mWindowManager == null) { stopSelf(); return; }

        mOverlayView = LayoutInflater.from(this).inflate(R.layout.overlay_gaming_bar, null);

        mParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        mParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        mParams.y = 50;

        bindViews();
        setupGovButtons();
        setupRamBoostButton();
        setupTapToExpand();

        mWindowManager.addView(mOverlayView, mParams);
        mHandler.post(mUpdateRunnable);
    }

    private void bindViews() {
        mCompact  = mOverlayView.findViewById(R.id.ov_compact);
        mExpanded = mOverlayView.findViewById(R.id.ov_expanded);

        mTxtCpuTemp = mOverlayView.findViewById(R.id.ov_cpu_temp);
        mTxtGpuTemp = mOverlayView.findViewById(R.id.ov_gpu_temp);
        mTxtRam     = mOverlayView.findViewById(R.id.ov_ram);
        mTxtBattery = mOverlayView.findViewById(R.id.ov_battery);

        mTxtCpuTempExp = mOverlayView.findViewById(R.id.ov_cpu_temp_exp);
        mTxtCpuFreqExp = mOverlayView.findViewById(R.id.ov_cpu_freq_exp);
        mTxtGpuTempExp = mOverlayView.findViewById(R.id.ov_gpu_temp_exp);
        mTxtGpuFreqExp = mOverlayView.findViewById(R.id.ov_gpu_freq_exp);
        mTxtRamExp     = mOverlayView.findViewById(R.id.ov_ram_exp);
        mTxtBatteryExp = mOverlayView.findViewById(R.id.ov_battery_exp);

        mGovPowersave   = mOverlayView.findViewById(R.id.ov_gov_powersave);
        mGovSchedutil   = mOverlayView.findViewById(R.id.ov_gov_schedutil);
        mGovPerformance = mOverlayView.findViewById(R.id.ov_gov_performance);
        mBtnRamBoost    = mOverlayView.findViewById(R.id.ov_btn_ram_boost);
    }

    private void setupTapToExpand() {
        final float TAP_SLOP = 8 * getResources().getDisplayMetrics().density;

        View.OnTouchListener tl = new View.OnTouchListener() {
            private int     initialX, initialY;
            private float   initialTouchX, initialTouchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX      = mParams.x;
                        initialY      = mParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        moved         = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - initialTouchX;
                        float dy = event.getRawY() - initialTouchY;
                        if (!moved && Math.hypot(dx, dy) < TAP_SLOP) return true;
                        moved     = true;
                        mParams.x = initialX + (int) dx;
                        mParams.y = initialY + (int) dy;
                        mWindowManager.updateViewLayout(mOverlayView, mParams);
                        return true;

                    case MotionEvent.ACTION_UP:
                        if (!moved) toggleExpanded();
                        return true;
                }
                return false;
            }
        };

        mCompact.setOnTouchListener(tl);
        mExpanded.setOnTouchListener(tl);
    }

    private void toggleExpanded() {
        mIsExpanded = !mIsExpanded;
        mCompact.setVisibility(mIsExpanded  ? View.GONE    : View.VISIBLE);
        mExpanded.setVisibility(mIsExpanded ? View.VISIBLE : View.GONE);
        // FLAG_NOT_FOCUSABLE stays set at all times, expanded or not. It only
        // governs whether this window can receive KEY events (back button,
        // volume, IME) — it has no effect on touch dispatch to the overlay's
        // own buttons, which is handled separately by FLAG_NOT_TOUCH_MODAL
        // and works identically either way. Clearing it on expand (as a
        // previous revision did) made the overlay steal focus from the game
        // underneath, so the back gesture got swallowed by this window
        // instead of reaching the game — nothing in the overlay handled it,
        // so it just silently did nothing.
    }

    private void setupGovButtons() {
        View.OnClickListener govListener = v -> {
            final String profile;
            if      (v.getId() == R.id.ov_gov_powersave)   profile = "powersave";
            else if (v.getId() == R.id.ov_gov_performance) profile = "performance";
            else                                            profile = "schedutil";

            BaseMetricActivity.sBgExecutor.execute(() -> {
                boolean ok = KernelManagerUtils.applyGovernorProfile(profile);
                if (ok) {
                    KernelManagerPrefs.setCpuGovernor(this, profile);
                    String gpuProfile = "performance".equals(profile) ? "performance"
                            : "powersave".equals(profile) ? "powersave" : "msm-adreno-tz";
                    KernelManagerPrefs.setGpuGovernor(this, gpuProfile);
                }
                mHandler.post(() -> {
                    updateGovButtonHighlight(profile);
                    if (!ok) Toast.makeText(this, "Failed to apply: " + profile, Toast.LENGTH_SHORT).show();
                });
            });
        };

        if (mGovPowersave   != null) mGovPowersave.setOnClickListener(govListener);
        if (mGovSchedutil   != null) mGovSchedutil.setOnClickListener(govListener);
        if (mGovPerformance != null) mGovPerformance.setOnClickListener(govListener);

        BaseMetricActivity.sBgExecutor.execute(() -> {
            String cur = KernelManagerUtils.getCurrentCpuGovernor();
            mHandler.post(() -> updateGovButtonHighlight(cur));
        });
    }

    private void updateGovButtonHighlight(String activeProfile) {
        int on  = 0xFFFFFFFF;
        int off = 0xFF888888;
        if (mGovPowersave   != null) ((TextView) mGovPowersave).setTextColor(  "powersave".equals(activeProfile)   ? on : off);
        if (mGovSchedutil   != null) ((TextView) mGovSchedutil).setTextColor(  "schedutil".equals(activeProfile)   ? on : off);
        if (mGovPerformance != null) ((TextView) mGovPerformance).setTextColor("performance".equals(activeProfile) ? on : off);
    }

    private void setupRamBoostButton() {
        if (mBtnRamBoost == null) return;
        mBtnRamBoost.setOnClickListener(v -> {
            mBtnRamBoost.setAlpha(0.5f);
            mBtnRamBoost.setClickable(false);
            BaseMetricActivity.sBgExecutor.execute(() -> {
                int killed = KernelManagerUtils.killBackgroundApps(this);
                try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                long[] mem   = KernelManagerUtils.getMemInfo();
                long   freeMb = mem[2] / 1024;
                mHandler.post(() -> {
                    mBtnRamBoost.setAlpha(1.0f);
                    mBtnRamBoost.setClickable(true);
                    String msg = killed > 0
                            ? String.format("Cleared %d apps · %d MB free", killed, freeMb)
                            : String.format("Nothing to clear · %d MB free", freeMb);
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                });
            });
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        sIsRunning = false;
        mHandler.removeCallbacks(mUpdateRunnable);
        if (mWindowManager != null && mOverlayView != null) {
            try { mWindowManager.removeView(mOverlayView); } catch (Exception ignored) {}
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
