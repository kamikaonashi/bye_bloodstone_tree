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
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.preference.ListPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.LayoutPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

import java.util.List;

public final class KernelManagerFragment extends SettingsBasePreferenceFragment {

    private static final String KEY_DASHBOARD_HEADER      = "kernel_dashboard_graphs";
    private static final String KEY_IO_SCHEDULER          = "io_scheduler_selector";
    private static final String KEY_TCP_CHOOSER           = "tcp_congestion_selector";
    private static final String KEY_CPU_GOVERNOR          = "cpu_governor_selector";
    private static final String KEY_GPU_GOVERNOR          = "gpu_governor_selector";
    private static final String KEY_GAMING_OVERLAY_TOGGLE = "gaming_overlay_toggle";
    private static final String KEY_APPLY_ON_BOOT         = "apply_on_boot_toggle";
    private static final String KEY_UI_THEME_SELECTOR     = "ui_theme_selector";

    private static final int OVERLAY_PERMISSION_REQ_CODE = 1337;
    private static final long POLL_INTERVAL_MS = 1_000L;

    private final Handler mUiHandler = new Handler(Looper.getMainLooper());

    private LiveGraphView mCpuGraph, mGpuGraph, mMemGraph, mNetGraph, mStorageGraph, mBatteryGraph;
    private TextView      mTxtNetSubtext, mTxtStorageSubtext, mTxtBatterySubtext;

    private TextView mProfileBtnBattery, mProfileBtnBalanced, mProfileBtnPerformance;

    // Bound only so applyDashboardTheme() can recolor them for flashback
    // themes — MODERN never touches these, the static XML drawables handle it.
    private FrameLayout mIconCpu, mIconRam, mIconGpu, mIconNet, mIconStorage, mIconBattery;
    private TextView    mIconLetterCpu, mIconLetterRam, mIconLetterGpu, mIconLetterNet, mIconLetterStorage, mIconLetterBattery;
    private TextView    mTitleCpu, mTitleRam, mTitleGpu, mTitleNet, mTitleStorage, mTitleBattery;
    private TextView    mSubtitleCpu, mSubtitleRam, mSubtitleGpu;
    private View        mCardCpu, mCardRam, mCardGpu, mCardNet, mCardStorage, mCardBattery;
    private TextView    mBtnTaskManager, mBtnWakeLock;

    private KernelManagerTheme mCurrentTheme = KernelManagerTheme.MODERN;

    private long mLastRxBytes = 0, mLastTxBytes = 0, mLastNetTime = 0;
    private long mLastPollTime = 0;

    private long mLastDiskReadSectors  = -1;
    private long mLastDiskWriteSectors = -1;
    private long mLastDiskTime         = -1;

    private final Runnable mPollDispatch = () ->
            BaseMetricActivity.sBgExecutor.execute(this::pollMetrics);

    private void pollMetrics() {
        long now = System.currentTimeMillis();
        mLastPollTime = now;

        int cpuCount    = KernelManagerUtils.getCpuCount();
        long cpuFreqSum = 0;
        for (int i = 0; i < cpuCount; i++) {
            long freq = KernelManagerUtils.getCpuFreq(i);
            cpuFreqSum += freq;
            KernelManagerUtils.updateCpuCache(i, freq);
        }
        final long avgCpuFreq = cpuFreqSum / cpuCount;

        final long gpuFreq = KernelManagerUtils.getGpuFreq();
        KernelManagerUtils.updateGpuCache(gpuFreq);

        final long[] mem = KernelManagerUtils.getMemInfo();
        KernelManagerUtils.updateRamCache(mem[1]);

        final long[] net = KernelManagerUtils.getNetworkTrafficBytes();
        final double combinedKb;
        final String netLabel;
        double rxKb = 0, txKb = 0;
        if (mLastNetTime > 0 && now > mLastNetTime) {
            double secs = (now - mLastNetTime) / 1000.0;
            rxKb = Math.max(net[0] - mLastRxBytes, 0) / secs / 1024.0;
            txKb = Math.max(net[1] - mLastTxBytes, 0) / secs / 1024.0;
            combinedKb = rxKb + txKb;
            netLabel = combinedKb >= 1024
                    ? String.format("↓↑ %.2f MB/s", combinedKb / 1024.0)
                    : String.format("↓↑ %.0f KB/s", combinedKb);
        } else {
            combinedKb = 0;
            netLabel   = "Measuring…";
        }
        mLastRxBytes = net[0];
        mLastTxBytes = net[1];
        mLastNetTime = now;
        KernelManagerUtils.updateNetCache((float) rxKb, (float) txKb);

        long[] sectors = KernelManagerUtils.getRawDiskSectors();
        long readKbps = 0, writeKbps = 0;
        if (sectors[0] >= 0) {
            if (mLastDiskTime > 0 && now > mLastDiskTime) {
                double secs      = (now - mLastDiskTime) / 1000.0;
                long readDelta   = Math.max(sectors[0] - mLastDiskReadSectors,  0);
                long writeDelta  = Math.max(sectors[1] - mLastDiskWriteSectors, 0);
                readKbps  = (long) (readDelta  / 2.0 / secs);
                writeKbps = (long) (writeDelta / 2.0 / secs);
            }
            mLastDiskReadSectors  = sectors[0];
            mLastDiskWriteSectors = sectors[1];
            mLastDiskTime = now;
        }
        final long storageKbps = readKbps + writeKbps;
        final String storageLabel = storageKbps >= 1024
                ? String.format("R+W %.1f MB/s", storageKbps / 1024.0)
                : String.format("R+W %d KB/s", storageKbps);
        KernelManagerUtils.updateStorageCache(readKbps, writeKbps);

        KernelManagerUtils.BatteryMetrics batt = KernelManagerUtils.getBatteryMetrics();
        final float battCurrentMa = (float) Math.abs(batt.currentMa);
        KernelManagerUtils.updateBatteryCurrentCache(battCurrentMa);
        final String battLabel = String.format("%.0f mA  %s", battCurrentMa, batt.status);

        mUiHandler.post(() -> {
            if (!isResumed()) return;

            if (mCpuGraph     != null) mCpuGraph.updateValue(avgCpuFreq);
            if (mGpuGraph     != null) mGpuGraph.updateValue(gpuFreq);
            if (mMemGraph     != null) mMemGraph.updateValue(mem[1]);
            if (mNetGraph     != null) mNetGraph.updateValue((float) combinedKb);
            if (mStorageGraph != null) mStorageGraph.updateValue(storageKbps);
            if (mBatteryGraph != null) mBatteryGraph.updateValue(battCurrentMa);

            if (mTxtNetSubtext     != null) mTxtNetSubtext.setText(netLabel);
            if (mTxtStorageSubtext != null) mTxtStorageSubtext.setText(storageLabel);
            if (mTxtBatterySubtext != null) mTxtBatterySubtext.setText(battLabel);
        });

        mUiHandler.postDelayed(mPollDispatch, POLL_INTERVAL_MS);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.kernel_manager_settings, rootKey);

        mCurrentTheme = getActivity() != null
                ? KernelManagerTheme.fromPrefsValue(KernelManagerPrefs.getUiTheme(getActivity()))
                : KernelManagerTheme.MODERN;

        LayoutPreference headerPref = findPreference(KEY_DASHBOARD_HEADER);
        if (headerPref != null) {
            mCpuGraph          = headerPref.findViewById(R.id.summary_cpu_graph);
            mMemGraph          = headerPref.findViewById(R.id.summary_memory_graph);
            mGpuGraph          = headerPref.findViewById(R.id.summary_gpu_graph);
            mNetGraph          = headerPref.findViewById(R.id.summary_network_graph);
            mStorageGraph      = headerPref.findViewById(R.id.summary_storage_graph);
            mBatteryGraph      = headerPref.findViewById(R.id.summary_battery_graph);
            mTxtNetSubtext     = headerPref.findViewById(R.id.txt_net_subtext);
            mTxtStorageSubtext = headerPref.findViewById(R.id.txt_storage_subtext);
            mTxtBatterySubtext = headerPref.findViewById(R.id.txt_battery_subtext);

            mProfileBtnBattery     = headerPref.findViewById(R.id.profile_btn_battery);
            mProfileBtnBalanced    = headerPref.findViewById(R.id.profile_btn_balanced);
            mProfileBtnPerformance = headerPref.findViewById(R.id.profile_btn_performance);

            // Bound purely for flashback theme overrides — see applyDashboardTheme().
            mCardCpu     = headerPref.findViewById(R.id.card_cpu_trigger);
            mCardRam     = headerPref.findViewById(R.id.card_ram_trigger);
            mCardGpu     = headerPref.findViewById(R.id.card_gpu_trigger);
            mCardNet     = headerPref.findViewById(R.id.card_network_trigger);
            mCardStorage = headerPref.findViewById(R.id.card_storage_trigger);
            mCardBattery = headerPref.findViewById(R.id.card_battery_trigger);

            mIconCpu     = headerPref.findViewById(R.id.icon_container_cpu);
            mIconRam     = headerPref.findViewById(R.id.icon_container_ram);
            mIconGpu     = headerPref.findViewById(R.id.icon_container_gpu);
            mIconNet     = headerPref.findViewById(R.id.icon_container_net);
            mIconStorage = headerPref.findViewById(R.id.icon_container_storage);
            mIconBattery = headerPref.findViewById(R.id.icon_container_battery);

            mIconLetterCpu     = headerPref.findViewById(R.id.icon_letter_cpu);
            mIconLetterRam     = headerPref.findViewById(R.id.icon_letter_ram);
            mIconLetterGpu     = headerPref.findViewById(R.id.icon_letter_gpu);
            mIconLetterNet     = headerPref.findViewById(R.id.icon_letter_net);
            mIconLetterStorage = headerPref.findViewById(R.id.icon_letter_storage);
            mIconLetterBattery = headerPref.findViewById(R.id.icon_letter_battery);

            mTitleCpu     = headerPref.findViewById(R.id.title_cpu);
            mTitleRam     = headerPref.findViewById(R.id.title_ram);
            mTitleGpu     = headerPref.findViewById(R.id.title_gpu);
            mTitleNet     = headerPref.findViewById(R.id.title_net);
            mTitleStorage = headerPref.findViewById(R.id.title_storage);
            mTitleBattery = headerPref.findViewById(R.id.title_battery);

            mSubtitleCpu = headerPref.findViewById(R.id.subtitle_cpu);
            mSubtitleRam = headerPref.findViewById(R.id.subtitle_ram);
            mSubtitleGpu = headerPref.findViewById(R.id.subtitle_gpu);

            // Dashboard summary graphs KEEP their corner label — this is the
            // compact "glance" view where the number is the only readout.
            BaseMetricActivity.sBgExecutor.execute(() -> {
                long cpuMax   = KernelManagerUtils.getCpuMaxFreq(0);
                long gpuMax   = KernelManagerUtils.getGpuMaxFreq();
                long memTotal = KernelManagerUtils.getMemInfo()[0];

                mUiHandler.post(() -> {
                    if (mCpuGraph != null) {
                        mCpuGraph.setMaxScale(cpuMax);
                        mCpuGraph.setGraphColor("#00E676");
                        mCpuGraph.setUnit("GHz");
                    }
                    if (mGpuGraph != null) {
                        mGpuGraph.setMaxScale(gpuMax);
                        mGpuGraph.setGraphColor("#D500F9");
                        mGpuGraph.setUnit("MHz");
                    }
                    if (mMemGraph != null) {
                        mMemGraph.setMaxScale(memTotal);
                        mMemGraph.setGraphColor("#00B0FF");
                        mMemGraph.setUnit("GB");
                    }
                    if (mNetGraph != null) {
                        mNetGraph.setMaxScale(10_240L);
                        mNetGraph.setGraphColor("#FF9100");
                        mNetGraph.setUnit("MB/s");
                    }
                    if (mStorageGraph != null) {
                        mStorageGraph.setMaxScale(500_000L);
                        mStorageGraph.setGraphColor("#00A876");
                        mStorageGraph.setUnit("MB/s");
                    }
                    if (mBatteryGraph != null) {
                        mBatteryGraph.setMaxScale(3_000L);
                        mBatteryGraph.setGraphColor("#C9A400");
                        mBatteryGraph.setUnit("mA");
                    }

                    // Flashback theme overrides run last, after every card's
                    // normal M3 setup — for MODERN this is a no-op and
                    // everything above stands exactly as set.
                    applyDashboardTheme(mCurrentTheme);
                });
            });

            mCardCpu.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), CpuDetailsActivity.class)));
            mCardRam.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), RamDetailsActivity.class)));
            mCardGpu.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), GpuDetailsActivity.class)));
            mCardNet.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), NetworkDetailsActivity.class)));
            mCardStorage.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), StorageDetailsActivity.class)));
            mCardBattery.setOnClickListener(v ->
                    startActivity(new Intent(getActivity(), BatteryDetailsActivity.class)));

            mBtnTaskManager = headerPref.findViewById(R.id.btn_process_manager_trigger);
            mBtnWakeLock    = headerPref.findViewById(R.id.btn_wakelock_trigger);

            if (mBtnTaskManager != null) {
                mBtnTaskManager.setOnClickListener(v ->
                        startActivity(new Intent(getActivity(), ProcessManagerActivity.class)));
            }
            if (mBtnWakeLock != null) {
                if (getContext() != null) {
                    mBtnWakeLock.setTextColor(
                            resolveThemeColor(getContext(), android.R.attr.textColorPrimary));
                }
                mBtnWakeLock.setOnClickListener(v ->
                        startActivity(new Intent(getActivity(), WakeLockDetailsActivity.class)));
            }

            setupProfileRow();
        }

        setupThemeSelector();
        setupGamingOverlayToggle();
        setupCpuGovernor();
        setupGpuGovernor();
        setupIoDropdown();
        setupTcpDropdown();
        setupApplyOnBootToggle();
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Screen-wide background for flashback themes. MODERN leaves this
        // untouched — the system's normal day/night background applies as
        // before. Only the preference list rows below the dashboard header
        // (governor dropdowns, categories) are NOT restyled per-theme; they
        // come from shared settingslib widgets rather than anything this
        // app draws itself, and reskinning those well is a much bigger
        // project than this flashback feature is meant to be. A dark
        // flashback background paired with the system's default light text
        // on those rows still reads reasonably, just not accent-colored.
        if (mCurrentTheme.isFlashback()) {
            view.setBackgroundColor(mCurrentTheme.backgroundColor());
            if (getListView() != null) {
                getListView().setBackgroundColor(mCurrentTheme.backgroundColor());
            }
        }
    }

    // ── Flashback dashboard theming ──────────────────────────────────────────

    /**
     * Applies a flashback theme's palette to every dashboard card, its
     * graph, and the two pill button rows. Does nothing at all for MODERN —
     * the existing static drawables and per-metric rainbow setGraphColor()
     * calls above already produced the current M3 look, untouched.
     */
    private void applyDashboardTheme(KernelManagerTheme theme) {
        if (!theme.isFlashback() || getContext() == null) return;

        // Material Classic gets its genuine two-tone Blue/Teal alternation
        // across cards; Holo and Gingerbread stay monochrome, matching how
        // those UIs actually looked (see KernelManagerTheme's class javadoc).
        boolean twoTone = theme == KernelManagerTheme.MATERIAL_CLASSIC;
        int accentA = theme.primaryAccent();
        int accentB = twoTone ? theme.secondaryAccent() : theme.primaryAccent();

        styleCard(theme, mCardCpu,     mCpuGraph,     mIconCpu,     mIconLetterCpu,     mTitleCpu,     mSubtitleCpu, accentA);
        styleCard(theme, mCardRam,     mMemGraph,     mIconRam,     mIconLetterRam,     mTitleRam,     mSubtitleRam, accentB);
        styleCard(theme, mCardGpu,     mGpuGraph,     mIconGpu,     mIconLetterGpu,     mTitleGpu,     mSubtitleGpu, accentA);
        styleCard(theme, mCardNet,     mNetGraph,     mIconNet,     mIconLetterNet,     mTitleNet,     null,         accentB);
        styleCard(theme, mCardStorage, mStorageGraph, mIconStorage, mIconLetterStorage, mTitleStorage, null,         accentA);
        styleCard(theme, mCardBattery, mBatteryGraph, mIconBattery, mIconLetterBattery, mTitleBattery, null,         accentB);

        if (mBtnTaskManager != null) setPillSelected(mBtnTaskManager, true);
        if (mBtnWakeLock    != null) setPillSelected(mBtnWakeLock, false);

        highlightActiveProfile(mCurrentProfileGovernorHint);
    }

    /** Tracks the governor last used to highlight the Profile row, so
     *  applyDashboardTheme() can re-run highlightActiveProfile() with theme
     *  colors after a recreate() without needing a fresh sysfs read. */
    private String mCurrentProfileGovernorHint = "schedutil";

    private void styleCard(KernelManagerTheme theme, View card, LiveGraphView graph,
                            FrameLayout iconContainer, TextView iconLetter,
                            TextView title, TextView subtitle, int accentColor) {
        if (card == null) return;
        float density = getResources().getDisplayMetrics().density;

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setColor(theme.cardColor());
        cardBg.setCornerRadius(theme.cardCornerRadiusDp() * density);
        if (theme.cardBorderColor() != 0) {
            cardBg.setStroke(Math.round(theme.cardBorderWidthDp() * density), theme.cardBorderColor());
        }
        card.setBackground(cardBg);
        card.setElevation(theme.cardElevationDp() * density);

        if (iconContainer != null) {
            GradientDrawable iconBg = new GradientDrawable();
            iconBg.setShape(GradientDrawable.OVAL);
            // Tonal circle at a period-plausible opacity — a touch stronger
            // on Material Classic's white cards than on Holo/Gingerbread's
            // black ones, since the same alpha reads very differently
            // against opposite-brightness backgrounds.
            int alpha = theme == KernelManagerTheme.MATERIAL_CLASSIC ? 30 : 55;
            iconBg.setColor((alpha << 24) | (accentColor & 0x00FFFFFF));
            iconContainer.setBackground(iconBg);
        }
        if (iconLetter != null) iconLetter.setTextColor(accentColor);
        if (title      != null) title.setTextColor(theme.primaryTextColor());
        if (subtitle   != null) subtitle.setTextColor(theme.secondaryTextColor());

        if (graph != null) {
            graph.setGraphColor(KernelManagerTheme.toHex(accentColor));
            graph.setCornerRadius(theme.cardCornerRadiusDp());
        }
    }

    // ── Theme selector ────────────────────────────────────────────────────────

    private void setupThemeSelector() {
        ListPreference pref = findPreference(KEY_UI_THEME_SELECTOR);
        if (pref == null || getActivity() == null) return;

        CharSequence[] entries = { "Modern", "Holo (2011)", "Material Classic (2014)", "Gingerbread (2010)" };
        CharSequence[] values  = { "MODERN", "HOLO", "MATERIAL_CLASSIC", "GINGERBREAD" };
        pref.setEntries(entries);
        pref.setEntryValues(values);

        String current = KernelManagerPrefs.getUiTheme(getActivity());
        pref.setValue(current);
        pref.setSummary(themeLabel(KernelManagerTheme.fromPrefsValue(current)));

        pref.setOnPreferenceChangeListener((p, newValue) -> {
            String selected = (String) newValue;
            if (getActivity() != null) {
                KernelManagerPrefs.setUiTheme(getActivity(), selected);
                // Deferred rather than called synchronously here: this
                // callback runs from inside the ListPreference's own
                // dialog-dismiss handling, and tearing down the Activity
                // via recreate() before that fragment transaction has
                // finished settling can crash with a FragmentManager
                // "state loss" exception. Posting lets the dialog dismissal
                // fully unwind first, then recreates on the next tick.
                mUiHandler.post(() -> {
                    if (getActivity() != null) getActivity().recreate();
                });
            }
            return true;
        });
    }

    private static String themeLabel(KernelManagerTheme theme) {
        switch (theme) {
            case HOLO:             return "Holo (2011)";
            case MATERIAL_CLASSIC: return "Material Classic (2014)";
            case GINGERBREAD:      return "Gingerbread (2010)";
            default:                return "Modern";
        }
    }

    // ── Gaming HUD toggle ─────────────────────────────────────────────────────

    private void setupGamingOverlayToggle() {
        SwitchPreferenceCompat pref = findPreference(KEY_GAMING_OVERLAY_TOGGLE);
        if (pref == null || getActivity() == null) return;

        pref.setChecked(OverlayService.isRunning());
        pref.setOnPreferenceChangeListener((p, newValue) -> {
            boolean enable = (Boolean) newValue;
            if (getActivity() == null) return false;

            if (enable) {
                if (!Settings.canDrawOverlays(getActivity())) {
                    startActivityForResult(
                            new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getActivity().getPackageName())),
                            OVERLAY_PERMISSION_REQ_CODE);
                    return false;
                }
                getActivity().startService(new Intent(getActivity(), OverlayService.class));
            } else {
                getActivity().stopService(new Intent(getActivity(), OverlayService.class));
            }
            return true;
        });
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != OVERLAY_PERMISSION_REQ_CODE || getActivity() == null) return;

        SwitchPreferenceCompat pref = findPreference(KEY_GAMING_OVERLAY_TOGGLE);
        if (Settings.canDrawOverlays(getActivity())) {
            if (pref != null) pref.setChecked(true);
            getActivity().startService(new Intent(getActivity(), OverlayService.class));
        } else {
            if (pref != null) pref.setChecked(false);
            Toast.makeText(getActivity(),
                    "Overlay permission denied — HUD cannot be shown",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ── Performance Profile pill row ─────────────────────────────────────────

    private void setupProfileRow() {
        if (mProfileBtnBattery == null || mProfileBtnBalanced == null || mProfileBtnPerformance == null) return;

        mProfileBtnBattery.setOnClickListener(v     -> applyProfile("powersave",   "battery"));
        mProfileBtnBalanced.setOnClickListener(v    -> applyProfile("schedutil",   "balanced"));
        mProfileBtnPerformance.setOnClickListener(v -> applyProfile("performance", "performance"));

        BaseMetricActivity.sBgExecutor.execute(() -> {
            String cur = KernelManagerUtils.getCurrentCpuGovernor();
            mUiHandler.post(() -> {
                mCurrentProfileGovernorHint = cur;
                highlightActiveProfile(cur);
            });
        });
    }

    private void applyProfile(String cpuProfile, String profileName) {
        BaseMetricActivity.sBgExecutor.execute(() -> {
            boolean ok = KernelManagerUtils.applyGovernorProfile(cpuProfile);
            if (ok && getActivity() != null) {
                KernelManagerPrefs.setCpuGovernor(getActivity(), cpuProfile);
                String gpuProfile = "performance".equals(cpuProfile) ? "performance"
                        : "powersave".equals(cpuProfile) ? "powersave" : "msm-adreno-tz";
                KernelManagerPrefs.setGpuGovernor(getActivity(), gpuProfile);
                KernelManagerPrefs.setActiveProfile(getActivity(), profileName);
            }
            mUiHandler.post(() -> {
                mCurrentProfileGovernorHint = cpuProfile;
                highlightActiveProfile(cpuProfile);
            });
        });
    }

    private void highlightActiveProfile(String activeCpuGovernor) {
        setPillSelected(mProfileBtnBattery,     "powersave".equals(activeCpuGovernor));
        setPillSelected(mProfileBtnBalanced,    "schedutil".equals(activeCpuGovernor));
        setPillSelected(mProfileBtnPerformance, "performance".equals(activeCpuGovernor));
    }

    /**
     * Handles both the M3 pill style (static drawables + theme-resolved
     * unselected text color) and, when a flashback theme is active, a
     * programmatically-built pill matching that theme's palette and corner
     * radius instead — used for both the Profile row and the Task
     * Manager/Wake Locks pair.
     */
    private void setPillSelected(TextView pill, boolean selected) {
        if (pill == null) return;

        if (mCurrentTheme.isFlashback()) {
            float density = getResources().getDisplayMetrics().density;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(mCurrentTheme.cardCornerRadiusDp() * density);
            if (selected) {
                bg.setColor(mCurrentTheme.primaryAccent());
                pill.setTextColor(mCurrentTheme == KernelManagerTheme.MATERIAL_CLASSIC
                        ? 0xFFFFFFFF : 0xFF000000);
            } else {
                bg.setColor(mCurrentTheme.cardColor());
                int borderColor = mCurrentTheme.cardBorderColor() != 0
                        ? mCurrentTheme.cardBorderColor()
                        : mCurrentTheme.primaryAccent(); // Holo's real button style used a
                                                          // colored outline for the unselected state
                bg.setStroke(Math.round(1 * density), borderColor);
                pill.setTextColor(mCurrentTheme.primaryTextColor());
            }
            pill.setBackground(bg);
            return;
        }

        // MODERN — unchanged
        pill.setBackgroundResource(selected
                ? R.drawable.pill_button_selected
                : R.drawable.pill_button_unselected);
        if (selected) {
            pill.setTextColor(0xFFFFFFFF);
        } else if (getContext() != null) {
            pill.setTextColor(resolveThemeColor(getContext(), android.R.attr.textColorPrimary));
        }
    }

    private static int resolveThemeColor(android.content.Context ctx, int attr) {
        TypedValue tv = new TypedValue();
        ctx.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    // ── Governor / tunable dropdowns ──────────────────────────────────────────

    private void setupCpuGovernor() {
        ListPreference pref = findPreference(KEY_CPU_GOVERNOR);
        if (pref == null) return;
        BaseMetricActivity.sBgExecutor.execute(() -> {
            List<String> governors = KernelManagerUtils.getAvailableCpuGovernors();
            String active          = KernelManagerUtils.getCurrentCpuGovernor();
            CharSequence[] entries = governors.toArray(new CharSequence[0]);
            mUiHandler.post(() -> {
                pref.setEntries(entries);
                pref.setEntryValues(entries);
                pref.setValue(active);
                pref.setSummary(active);
            });
        });
        pref.setOnPreferenceChangeListener((prefObj, newValue) -> {
            String selection = (String) newValue;
            BaseMetricActivity.sBgExecutor.execute(() -> {
                boolean ok = KernelManagerUtils.setCpuGovernor(selection);
                if (ok && getActivity() != null) {
                    KernelManagerPrefs.setCpuGovernor(getActivity(), selection);
                    KernelManagerPrefs.setActiveProfile(getActivity(), "custom");
                }
                if (ok) mUiHandler.post(() -> {
                    pref.setSummary(selection);
                    mCurrentProfileGovernorHint = selection;
                    highlightActiveProfile(selection);
                });
            });
            return true;
        });
    }

    private void setupGpuGovernor() {
        ListPreference pref = findPreference(KEY_GPU_GOVERNOR);
        if (pref == null) return;
        BaseMetricActivity.sBgExecutor.execute(() -> {
            List<String> governors = KernelManagerUtils.getAvailableGpuGovernors();
            String active          = KernelManagerUtils.getCurrentGpuGovernor();
            CharSequence[] entries = governors.toArray(new CharSequence[0]);
            mUiHandler.post(() -> {
                pref.setEntries(entries);
                pref.setEntryValues(entries);
                pref.setValue(active);
                pref.setSummary(active);
            });
        });
        pref.setOnPreferenceChangeListener((prefObj, newValue) -> {
            String selection = (String) newValue;
            BaseMetricActivity.sBgExecutor.execute(() -> {
                boolean ok = KernelManagerUtils.setGpuGovernor(selection);
                if (ok && getActivity() != null) {
                    KernelManagerPrefs.setGpuGovernor(getActivity(), selection);
                    KernelManagerPrefs.setActiveProfile(getActivity(), "custom");
                }
                if (ok) mUiHandler.post(() -> pref.setSummary(selection));
            });
            return true;
        });
    }

    private void setupIoDropdown() {
        ListPreference ioPref = findPreference(KEY_IO_SCHEDULER);
        if (ioPref == null) return;
        BaseMetricActivity.sBgExecutor.execute(() -> {
            List<String> schedulers = KernelManagerUtils.getAvailableIoSchedulers();
            String active           = KernelManagerUtils.getCurrentIoScheduler();
            CharSequence[] entries  = schedulers.toArray(new CharSequence[0]);
            mUiHandler.post(() -> {
                ioPref.setEntries(entries);
                ioPref.setEntryValues(entries);
                ioPref.setValue(active);
                ioPref.setSummary(active.toUpperCase());
            });
        });
        ioPref.setOnPreferenceChangeListener((pref, newValue) -> {
            String selection = (String) newValue;
            BaseMetricActivity.sBgExecutor.execute(() -> {
                boolean ok = KernelManagerUtils.setIoScheduler(selection);
                if (ok && getActivity() != null) {
                    KernelManagerPrefs.setIoScheduler(getActivity(), selection);
                }
                if (ok) mUiHandler.post(() -> ioPref.setSummary(selection.toUpperCase()));
            });
            return true;
        });
    }

    private void setupTcpDropdown() {
        ListPreference tcpPref = findPreference(KEY_TCP_CHOOSER);
        if (tcpPref == null) return;
        BaseMetricActivity.sBgExecutor.execute(() -> {
            List<String> modes     = KernelManagerUtils.getAvailableTcpCongestion();
            String active          = KernelManagerUtils.getCurrentTcpCongestion();
            CharSequence[] entries = modes.toArray(new CharSequence[0]);
            mUiHandler.post(() -> {
                tcpPref.setEntries(entries);
                tcpPref.setEntryValues(entries);
                tcpPref.setValue(active);
                tcpPref.setSummary(active.toUpperCase());
            });
        });
        tcpPref.setOnPreferenceChangeListener((pref, newValue) -> {
            String selection = (String) newValue;
            BaseMetricActivity.sBgExecutor.execute(() -> {
                boolean ok = KernelManagerUtils.setTcpCongestion(selection);
                if (ok) mUiHandler.post(() -> tcpPref.setSummary(selection.toUpperCase()));
            });
            return true;
        });
    }

    private void setupApplyOnBootToggle() {
        SwitchPreferenceCompat pref = findPreference(KEY_APPLY_ON_BOOT);
        if (pref == null || getActivity() == null) return;
        pref.setChecked(KernelManagerPrefs.isApplyOnBootEnabled(getActivity()));
        pref.setOnPreferenceChangeListener((p, newValue) -> {
            if (getActivity() != null) {
                KernelManagerPrefs.setApplyOnBoot(getActivity(), (Boolean) newValue);
            }
            return true;
        });
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    @Override
    public void onResume() {
        super.onResume();
        mLastPollTime = 0;
        mUiHandler.post(mPollDispatch);

        SwitchPreferenceCompat overlayPref = findPreference(KEY_GAMING_OVERLAY_TOGGLE);
        if (overlayPref != null) overlayPref.setChecked(OverlayService.isRunning());
    }

    @Override
    public void onPause() {
        super.onPause();
        mUiHandler.removeCallbacks(mPollDispatch);
    }
}
