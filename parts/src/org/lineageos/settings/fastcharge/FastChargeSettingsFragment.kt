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

import android.app.AlertDialog
import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R

class FastChargeSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var fastChargeUtils: FastChargeUtils
    private var normalChargerPreference: ListPreference? = null
    private var usbChargerPreference: TwoStatePreference? = null
    private var thermalBoostPreference: TwoStatePreference? = null
    private var bypassChargePreference: TwoStatePreference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.fastcharge_settings, rootKey)

        fastChargeUtils = FastChargeUtils(requireActivity())

        normalChargerPreference = findPreference(KEY_NORMAL_CHARGER)
        normalChargerPreference?.apply {
            val supported = fastChargeUtils.isNodeAccessible(FastChargeUtils.NORMAL_CHARGE_NODE)
            isEnabled = supported
            if (supported) {
                val mode = fastChargeUtils.normalFastChargeMode
                value = mode.toString()
                updateNormalChargeSummary(mode)
                onPreferenceChangeListener = this@FastChargeSettingsFragment
            } else {
                setSummary(R.string.fastcharge_normal_unavailable)
            }
        }

        usbChargerPreference = setUpSwitch(
            KEY_USB_CHARGER,
            fastChargeUtils.isNodeAccessible(FastChargeUtils.USB_CHARGE_NODE),
            fastChargeUtils.isUsbFastChargeEnabled,
            R.string.fastcharge_usb_unavailable
        )
        thermalBoostPreference = setUpSwitch(
            KEY_THERMAL_BOOST,
            fastChargeUtils.isThermalBoostSupported,
            fastChargeUtils.isThermalBoostEnabled,
            R.string.fastcharge_normal_unavailable
        )
        bypassChargePreference = setUpSwitch(
            KEY_BYPASS_CHARGE,
            fastChargeUtils.isBypassChargeSupported,
            fastChargeUtils.isBypassChargeEnabled,
            R.string.fastcharge_bypass_unavailable
        )
    }

    private fun setUpSwitch(
        key: String,
        supported: Boolean,
        checked: Boolean,
        unavailableSummary: Int
    ): TwoStatePreference? = findPreference<TwoStatePreference>(key)?.apply {
        isEnabled = supported
        if (supported) {
            isChecked = checked
            onPreferenceChangeListener = this@FastChargeSettingsFragment
        } else {
            setSummary(unavailableSummary)
        }
    }

    private fun updateNormalChargeSummary(mode: Int) {
        val entries = resources.getStringArray(R.array.fastcharge_modes_entries)
        if (mode in entries.indices) {
            normalChargerPreference?.summary = entries[mode]
        } else {
            normalChargerPreference?.setSummary(R.string.fastcharge_normal_summary)
        }
    }

    /** Asks for confirmation, [apply] runs once the user accepted. */
    private fun confirm(
        pref: TwoStatePreference?,
        title: Int,
        message: Int,
        apply: () -> Unit
    ) {
        AlertDialog.Builder(requireActivity())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                apply()
                pref?.isChecked = true
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> pref?.isChecked = false }
            .show()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        when (preference.key) {
            KEY_NORMAL_CHARGER -> {
                val mode = newValue as String
                fastChargeUtils.setNormalFastChargeMode(mode)
                updateNormalChargeSummary(mode.toInt())
            }
            KEY_USB_CHARGER -> fastChargeUtils.enableUsbFastCharge(newValue as Boolean)
            KEY_THERMAL_BOOST -> {
                if (newValue as Boolean) {
                    confirm(
                        thermalBoostPreference,
                        R.string.fastcharge_thermal_title,
                        R.string.fastcharge_thermal_warning
                    ) { fastChargeUtils.enableThermalBoost(true) }
                    return false
                }
                fastChargeUtils.enableThermalBoost(false)
            }
            KEY_BYPASS_CHARGE -> {
                if (newValue as Boolean) {
                    confirm(
                        bypassChargePreference,
                        R.string.fastcharge_bypass_title,
                        R.string.fastcharge_bypass_warning
                    ) { fastChargeUtils.enableBypassCharge(true) }
                    return false
                }
                fastChargeUtils.enableBypassCharge(false)
            }
            else -> return false
        }
        return true
    }

    private companion object {
        const val KEY_NORMAL_CHARGER = "fastcharge_normal"
        const val KEY_USB_CHARGER = "fastcharge_usb"
        const val KEY_THERMAL_BOOST = "thermal_boost"
        const val KEY_BYPASS_CHARGE = "bypass_charge"
    }
}
