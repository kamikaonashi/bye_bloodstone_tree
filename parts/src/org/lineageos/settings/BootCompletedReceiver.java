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

package org.lineageos.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.content.SharedPreferences;
import android.os.SystemProperties;
import androidx.preference.PreferenceManager;

import org.lineageos.settings.thermal.ThermalUtils;
import org.lineageos.settings.resolution.ResolutionUtils;
import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.utils.FileUtils;
import org.lineageos.settings.dirac.DiracUtils;
import org.lineageos.settings.kernelmanager.KernelManagerPrefs;
import org.lineageos.settings.kernelmanager.KernelManagerUtils;

public class BootCompletedReceiver extends BroadcastReceiver {
    private static final boolean DEBUG = false;
    private static final String TAG = "XiaomiParts";
    private static final String DC_DIMMING_ENABLE_KEY = "dc_dimming_enable";
    private static final String DC_DIMMING_NODE = "/sys/devices/platform/soc/soc:qcom,dsi-display-primary/dimlayer_exposure";
    private static final String HEAVY_MODE_KEY = "original_haptics_pref";
    private static final String HEAVY_MODE_NODE = "/sys/class/leds/vibrator/heavy_mode";

    @Override
    public void onReceive(final Context context, Intent intent) {
    SharedPreferences sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (DEBUG)
            Log.d(TAG, "Received boot completed intent");
 
        try {
            DiracUtils.getInstance(context);
        } catch (Exception e) {
            Log.d(TAG, "Dirac is not present in system");
        }
 
        ThermalUtils.startService(context);
        RefreshUtils.startService(context);
        ResolutionUtils.startService(context);

        // DC Dimming
        FileUtils.enableService(context);
        boolean dcDimmingEnabled = sharedPrefs.getBoolean(DC_DIMMING_ENABLE_KEY, false);
        FileUtils.writeLine(DC_DIMMING_NODE, dcDimmingEnabled ? "1" : "0");

        // Heavy mode haptics
        boolean heavyModeEnabled = sharedPrefs.getBoolean(HEAVY_MODE_KEY, false);
        FileUtils.writeLine(HEAVY_MODE_NODE, heavyModeEnabled ? "1" : "0");

        // Kernel Manager — reapply saved CPU/GPU governor and I/O scheduler.
        // These sysfs nodes always reset to kernel defaults on power-on, same
        // reason DC Dimming and heavy-mode haptics need reapplying above; TCP
        // congestion control is NOT handled here since it already persists on
        // its own via the vendor.darkmoon.tcp_congestion property + init.rc
        // trigger, independent of this receiver.
        try {
            reapplyKernelManagerSettings(context);
        } catch (Exception e) {
            Log.e(TAG, "Failed to reapply Kernel Manager settings on boot", e);
        }
    }

    private void reapplyKernelManagerSettings(Context context) {
        if (!KernelManagerPrefs.isApplyOnBootEnabled(context)) return;
        if (!KernelManagerPrefs.hasSavedSettings(context)) return;

        String cpuGov = KernelManagerPrefs.getCpuGovernor(context, null);
        if (cpuGov != null) {
            boolean ok = KernelManagerUtils.setCpuGovernor(cpuGov);
            if (DEBUG) Log.d(TAG, "Reapplied CPU governor: " + cpuGov + " (ok=" + ok + ")");
        }

        String gpuGov = KernelManagerPrefs.getGpuGovernor(context, null);
        if (gpuGov != null) {
            boolean ok = KernelManagerUtils.setGpuGovernor(gpuGov);
            if (DEBUG) Log.d(TAG, "Reapplied GPU governor: " + gpuGov + " (ok=" + ok + ")");
        }

        String ioSched = KernelManagerPrefs.getIoScheduler(context, null);
        if (ioSched != null) {
            boolean ok = KernelManagerUtils.setIoScheduler(ioSched);
            if (DEBUG) Log.d(TAG, "Reapplied I/O scheduler: " + ioSched + " (ok=" + ok + ")");
        }
    }
}
