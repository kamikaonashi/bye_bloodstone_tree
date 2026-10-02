/*
 * Copyright (C) 2015 The CyanogenMod Project
 *               2017-2019 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.preference.PreferenceManager
import org.lineageos.settings.dirac.DiracUtils
import org.lineageos.settings.display.DcDimming
import org.lineageos.settings.kernelmanager.KernelManagerPrefs
import org.lineageos.settings.kernelmanager.KernelManagerUtils
import org.lineageos.settings.refreshrate.RefreshUtils
import org.lineageos.settings.resolution.ResolutionUtils
import org.lineageos.settings.utils.FileUtils

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (DEBUG) Log.d(TAG, "Received boot completed intent")

        try {
            DiracUtils.getInstance(context)
        } catch (e: Exception) {
            Log.d(TAG, "Dirac is not present in system")
        }

        RefreshUtils.startService(context)
        ResolutionUtils.startService(context)

        // DC Dimming
        FileUtils.enableService(context)
        FileUtils.writeLine(DcDimming.NODE, if (DcDimming.isEnabled(context)) "1" else "0")

        // Heavy mode haptics
        val heavyModeEnabled = prefs.getBoolean(HEAVY_MODE_KEY, false)
        FileUtils.writeLine(HEAVY_MODE_NODE, if (heavyModeEnabled) "1" else "0")

        // Kernel Manager: reapply the saved CPU/GPU governor and I/O scheduler. These
        // sysfs nodes always reset to kernel defaults on power-on, same reason DC
        // dimming and heavy-mode haptics need reapplying above. TCP congestion control
        // is NOT handled here since it already persists on its own via the
        // vendor.darkmoon.tcp_congestion property + init.rc trigger.
        try {
            reapplyKernelManagerSettings(context)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to reapply Kernel Manager settings on boot", e)
        }
    }

    private fun reapplyKernelManagerSettings(context: Context) {
        if (!KernelManagerPrefs.isApplyOnBootEnabled(context)) return
        if (!KernelManagerPrefs.hasSavedSettings(context)) return

        KernelManagerPrefs.getCpuGovernor(context, null)?.let {
            val ok = KernelManagerUtils.setCpuGovernor(it)
            if (DEBUG) Log.d(TAG, "Reapplied CPU governor: $it (ok=$ok)")
        }
        KernelManagerPrefs.getGpuGovernor(context, null)?.let {
            val ok = KernelManagerUtils.setGpuGovernor(it)
            if (DEBUG) Log.d(TAG, "Reapplied GPU governor: $it (ok=$ok)")
        }
        KernelManagerPrefs.getIoScheduler(context, null)?.let {
            val ok = KernelManagerUtils.setIoScheduler(it)
            if (DEBUG) Log.d(TAG, "Reapplied I/O scheduler: $it (ok=$ok)")
        }
    }

    private companion object {
        const val DEBUG = false
        const val TAG = "XiaomiParts"
        const val HEAVY_MODE_KEY = "original_haptics_pref"
        const val HEAVY_MODE_NODE = "/sys/class/leds/vibrator/heavy_mode"
    }
}
