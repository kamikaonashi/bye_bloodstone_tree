/*
 * Copyright (C) 2025 KamiKaonashi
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

package org.lineageos.settings.fastcharge

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.preference.PreferenceManager
import org.lineageos.settings.utils.FileUtils

class FastChargeUtils(context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val resolver = context.contentResolver

    val normalFastChargeMode: Int
        get() = FileUtils.readOneLine(NORMAL_CHARGE_NODE)?.trim()?.toIntOrNull() ?: MODE_30W

    val isUsbFastChargeEnabled: Boolean
        get() = FileUtils.readOneLine(USB_CHARGE_NODE) == "1"

    val isThermalBoostEnabled: Boolean
        get() = FileUtils.readOneLine(THERMAL_BOOST_NODE) == "1"

    val isBypassChargeEnabled: Boolean
        get() = FileUtils.readOneLine(BYPASS_CHARGE_NODE) == "1"

    val isThermalBoostSupported: Boolean
        get() = isNodeAccessible(THERMAL_BOOST_NODE)

    val isBypassChargeSupported: Boolean
        get() = isNodeAccessible(BYPASS_CHARGE_NODE)

    fun isNodeAccessible(node: String): Boolean = FileUtils.fileExists(node)

    fun setNormalFastChargeMode(mode: String) {
        FileUtils.writeLine(NORMAL_CHARGE_NODE, mode)
        prefs.edit().putString(PREF_NORMAL_CHARGE, mode).apply()
    }

    fun enableUsbFastCharge(enable: Boolean) {
        FileUtils.writeLine(USB_CHARGE_NODE, if (enable) "1" else "0")
        prefs.edit().putBoolean(PREF_USB_CHARGE, enable).apply()
    }

    fun enableThermalBoost(enable: Boolean) {
        FileUtils.writeLine(THERMAL_BOOST_NODE, if (enable) "1" else "0")
        prefs.edit().putBoolean(PREF_THERMAL_BOOST, enable).apply()
    }

    fun enableBypassCharge(enable: Boolean) {
        try {
            if (enable) {
                backupChargingControlSettings()

                // Configure Charging Control for bypass mode: the minimum limit
                // makes the charger stop, bypass is then enabled on top of it
                setChargingControlEnabled(true)
                setChargingControlMode(MODE_LIMIT)
                setChargingControlLimit(CC_LIMIT_MIN)

                FileUtils.writeLine(BYPASS_CHARGE_NODE, "1")
            } else {
                // Disable bypass charging first
                FileUtils.writeLine(BYPASS_CHARGE_NODE, "0")

                restoreChargingControlSettings()
            }

            prefs.edit().putBoolean(PREF_BYPASS_CHARGE, enable).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write bypass charge status", e)
        }
    }

    // Charging Control helpers
    private fun isChargingControlEnabled() =
        Settings.System.getInt(resolver, KEY_CHARGING_CONTROL_ENABLED, 0) != 0

    private fun setChargingControlEnabled(enabled: Boolean) {
        Settings.System.putInt(resolver, KEY_CHARGING_CONTROL_ENABLED, if (enabled) 1 else 0)
    }

    private fun getChargingControlMode() =
        Settings.System.getInt(resolver, KEY_CHARGING_CONTROL_MODE, MODE_AUTO)

    private fun setChargingControlMode(mode: Int) {
        Settings.System.putInt(resolver, KEY_CHARGING_CONTROL_MODE, mode)
    }

    private fun getChargingControlLimit() =
        Settings.System.getInt(resolver, KEY_CHARGING_CONTROL_LIMIT, CC_LIMIT_DEF)

    private fun setChargingControlLimit(limit: Int) {
        if (limit !in CC_LIMIT_MIN..CC_LIMIT_MAX) return
        Settings.System.putInt(resolver, KEY_CHARGING_CONTROL_LIMIT, limit)
    }

    // Backup and restore of the Charging Control settings
    private fun backupChargingControlSettings() {
        prefs.edit()
            .putInt(BACKUP_PREFIX + KEY_CHARGING_CONTROL_MODE, getChargingControlMode())
            .putInt(BACKUP_PREFIX + KEY_CHARGING_CONTROL_LIMIT, getChargingControlLimit())
            .putBoolean(BACKUP_PREFIX + KEY_CHARGING_CONTROL_ENABLED, isChargingControlEnabled())
            .apply()
    }

    private fun restoreChargingControlSettings() {
        setChargingControlLimit(
            prefs.getInt(BACKUP_PREFIX + KEY_CHARGING_CONTROL_LIMIT, CC_LIMIT_DEF)
        )
        setChargingControlMode(
            prefs.getInt(BACKUP_PREFIX + KEY_CHARGING_CONTROL_MODE, MODE_AUTO)
        )
        setChargingControlEnabled(
            prefs.getBoolean(BACKUP_PREFIX + KEY_CHARGING_CONTROL_ENABLED, false)
        )
    }

    companion object {
        private const val TAG = "FastChargeUtils"

        const val NORMAL_CHARGE_NODE = "/sys/kernel/fastchgtoggle/mode"
        const val USB_CHARGE_NODE = "/sys/kernel/fast_charge/force_fast_charge"
        const val THERMAL_BOOST_NODE = "/sys/kernel/fastchgtoggle/thermals"
        const val BYPASS_CHARGE_NODE = "/sys/class/qcom-battery/input_suspend"

        private const val PREF_NORMAL_CHARGE = "fastcharge_normal"
        private const val PREF_USB_CHARGE = "fastcharge_usb"
        private const val PREF_THERMAL_BOOST = "thermal_boost"
        private const val PREF_BYPASS_CHARGE = "bypass_charge"

        // Charging modes
        const val MODE_30W = 2
        const val MODE_15W = 1
        const val MODE_8W = 0

        // Charging Control settings
        private const val KEY_CHARGING_CONTROL_ENABLED = "charging_control_enabled"
        private const val KEY_CHARGING_CONTROL_MODE = "charging_control_mode"
        private const val KEY_CHARGING_CONTROL_LIMIT = "charging_control_charging_limit"
        private const val BACKUP_PREFIX = "backup_"

        // From Lineage HealthInterface
        private const val MODE_AUTO = 1
        private const val MODE_LIMIT = 3

        private const val CC_LIMIT_MIN = 10
        private const val CC_LIMIT_MAX = 100
        private const val CC_LIMIT_DEF = 80
    }
}
