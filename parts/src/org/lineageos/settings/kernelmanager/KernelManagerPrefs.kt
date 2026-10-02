/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists the user's chosen tunables so BootCompletedReceiver can reapply
 * them automatically after every reboot.
 *
 * Sysfs nodes for CPU/GPU governor and I/O scheduler always reset to kernel
 * defaults on power-on, that's normal kernel behavior. Without this
 * persistence layer every setting change made through Kernel Manager would
 * silently revert on the next boot. TCP congestion control already persists
 * on its own via the persist.vendor.darkmoon.tcp_congestion property + init.rc
 * trigger, so it's intentionally not duplicated here.
 */
object KernelManagerPrefs {
    private const val PREFS_NAME = "kernel_manager_prefs"

    private const val KEY_CPU_GOVERNOR = "cpu_governor"
    private const val KEY_GPU_GOVERNOR = "gpu_governor"
    private const val KEY_IO_SCHEDULER = "io_scheduler"
    private const val KEY_ACTIVE_PROFILE = "active_profile"
    private const val KEY_APPLY_ON_BOOT = "apply_on_boot"
    private const val KEY_UI_THEME = "ui_theme"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun setCpuGovernor(ctx: Context, value: String) {
        prefs(ctx).edit().putString(KEY_CPU_GOVERNOR, value).apply()
    }

    fun getCpuGovernor(ctx: Context, fallback: String?): String? =
        prefs(ctx).getString(KEY_CPU_GOVERNOR, fallback)

    fun setGpuGovernor(ctx: Context, value: String) {
        prefs(ctx).edit().putString(KEY_GPU_GOVERNOR, value).apply()
    }

    fun getGpuGovernor(ctx: Context, fallback: String?): String? =
        prefs(ctx).getString(KEY_GPU_GOVERNOR, fallback)

    fun setIoScheduler(ctx: Context, value: String) {
        prefs(ctx).edit().putString(KEY_IO_SCHEDULER, value).apply()
    }

    fun getIoScheduler(ctx: Context, fallback: String?): String? =
        prefs(ctx).getString(KEY_IO_SCHEDULER, fallback)

    /** Name of the preset set by the profile row, or "custom". */
    fun setActiveProfile(ctx: Context, profile: String) {
        prefs(ctx).edit().putString(KEY_ACTIVE_PROFILE, profile).apply()
    }

    fun setApplyOnBoot(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_APPLY_ON_BOOT, enabled).apply()
    }

    /** Defaults to true, most people using a kernel manager want persistence. */
    fun isApplyOnBootEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_APPLY_ON_BOOT, true)

    fun setUiTheme(ctx: Context, theme: KernelManagerTheme) {
        prefs(ctx).edit().putString(KEY_UI_THEME, theme.name).apply()
    }

    fun getUiTheme(ctx: Context): KernelManagerTheme =
        KernelManagerTheme.fromPrefsValue(prefs(ctx).getString(KEY_UI_THEME, null))

    /** True once the user has changed anything, i.e. there's something worth reapplying. */
    fun hasSavedSettings(ctx: Context): Boolean = prefs(ctx).let {
        it.contains(KEY_CPU_GOVERNOR) || it.contains(KEY_GPU_GOVERNOR) ||
            it.contains(KEY_IO_SCHEDULER)
    }
}
