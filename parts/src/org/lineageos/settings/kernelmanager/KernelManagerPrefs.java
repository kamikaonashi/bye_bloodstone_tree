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

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Persists the user's chosen tunables so BootCompletedReceiver can reapply
 * them automatically after every reboot.
 *
 * Sysfs nodes for CPU/GPU governor and I/O scheduler always reset to kernel
 * defaults on power-on — that's normal kernel behavior, not a bug in this
 * app. Without this persistence layer every setting change made through
 * Kernel Manager would silently revert on the next boot, which is exactly
 * the pain point Franco Kernel Manager's "init.d"-style persistence solved
 * on rooted devices. TCP congestion control already persists on its own via
 * the vendor.darkmoon.tcp_congestion property + init.rc trigger, so it's
 * intentionally not duplicated here.
 */
public final class KernelManagerPrefs {

    private static final String PREFS_NAME = "kernel_manager_prefs";

    private static final String KEY_CPU_GOVERNOR   = "cpu_governor";
    private static final String KEY_GPU_GOVERNOR   = "gpu_governor";
    private static final String KEY_IO_SCHEDULER   = "io_scheduler";
    private static final String KEY_ACTIVE_PROFILE = "active_profile"; // "battery"|"balanced"|"performance"|"custom"
    private static final String KEY_APPLY_ON_BOOT  = "apply_on_boot";
    private static final String KEY_UI_THEME       = "ui_theme"; // "MODERN"|"HOLO"|"MATERIAL_CLASSIC"|"GINGERBREAD"

    private KernelManagerPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void setCpuGovernor(Context ctx, String value) {
        prefs(ctx).edit().putString(KEY_CPU_GOVERNOR, value).apply();
    }

    public static String getCpuGovernor(Context ctx, String fallback) {
        return prefs(ctx).getString(KEY_CPU_GOVERNOR, fallback);
    }

    public static void setGpuGovernor(Context ctx, String value) {
        prefs(ctx).edit().putString(KEY_GPU_GOVERNOR, value).apply();
    }

    public static String getGpuGovernor(Context ctx, String fallback) {
        return prefs(ctx).getString(KEY_GPU_GOVERNOR, fallback);
    }

    public static void setIoScheduler(Context ctx, String value) {
        prefs(ctx).edit().putString(KEY_IO_SCHEDULER, value).apply();
    }

    public static String getIoScheduler(Context ctx, String fallback) {
        return prefs(ctx).getString(KEY_IO_SCHEDULER, fallback);
    }

    /** Bundles CPU+GPU governor under one preset name — set by the Profiles row. */
    public static void setActiveProfile(Context ctx, String profile) {
        prefs(ctx).edit().putString(KEY_ACTIVE_PROFILE, profile).apply();
    }

    public static String getActiveProfile(Context ctx) {
        return prefs(ctx).getString(KEY_ACTIVE_PROFILE, "balanced");
    }

    public static void setApplyOnBoot(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_APPLY_ON_BOOT, enabled).apply();
    }

    /** Defaults to true — most people installing a kernel manager want persistence. */
    public static boolean isApplyOnBootEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_APPLY_ON_BOOT, true);
    }

    public static void setUiTheme(Context ctx, String themeName) {
        prefs(ctx).edit().putString(KEY_UI_THEME, themeName).apply();
    }

    /** Returns the raw stored theme name ("MODERN" by default) — callers
     *  should pass this through KernelManagerTheme.fromPrefsValue() rather
     *  than trusting it directly, since it's plain SharedPreferences text. */
    public static String getUiTheme(Context ctx) {
        return prefs(ctx).getString(KEY_UI_THEME, "MODERN");
    }

    /** True once the user has changed anything — i.e. there's something worth reapplying. */
    public static boolean hasSavedSettings(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains(KEY_CPU_GOVERNOR) || p.contains(KEY_GPU_GOVERNOR) || p.contains(KEY_IO_SCHEDULER);
    }
}
