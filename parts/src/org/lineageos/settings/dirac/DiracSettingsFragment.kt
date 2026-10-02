/*
 * Copyright (C) 2018,2020 The LineageOS Project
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

package org.lineageos.settings.dirac

import android.os.Bundle
import android.util.Log
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreference
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R

class DiracSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var switchBar: MainSwitchPreference
    private lateinit var headsetType: ListPreference
    private lateinit var preset: ListPreference
    private lateinit var hifi: SwitchPreference
    private lateinit var scenes: ListPreference
    private var diracUtils: DiracUtils? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.dirac_settings, rootKey)

        diracUtils = try {
            DiracUtils.getInstance(requireActivity())
        } catch (e: Exception) {
            Log.d(TAG, "Dirac is not present in system")
            null
        }

        val enhancerEnabled = diracUtils?.isDiracEnabled ?: false
        switchBar = findPreference(PREF_ENABLE)!!
        switchBar.onPreferenceChangeListener = this
        switchBar.isChecked = enhancerEnabled

        headsetType = findPreference(PREF_HEADSET)!!
        headsetType.onPreferenceChangeListener = this

        preset = findPreference(PREF_PRESET)!!
        preset.onPreferenceChangeListener = this

        hifi = findPreference(PREF_HIFI)!!
        hifi.onPreferenceChangeListener = this

        val hifiEnable = diracUtils?.hifiMode ?: false
        headsetType.isEnabled = !hifiEnable && enhancerEnabled
        preset.isEnabled = !hifiEnable && enhancerEnabled
        hifi.isEnabled = enhancerEnabled

        scenes = findPreference(PREF_SCENE)!!
        scenes.onPreferenceChangeListener = this
        scenes.isEnabled = enhancerEnabled
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val dirac = diracUtils ?: return false
        when (preference.key) {
            PREF_ENABLE -> {
                val isChecked = newValue as Boolean
                switchBar.isChecked = isChecked

                dirac.setEnabled(isChecked)
                hifi.isEnabled = isChecked
                headsetType.isEnabled = isChecked
                preset.isEnabled = isChecked
                scenes.isEnabled = isChecked

                if (!isChecked) {
                    hifi.isChecked = false
                    dirac.setHifiMode(0)
                }
            }
            PREF_HEADSET -> dirac.setHeadsetType(newValue.toString().toInt())
            PREF_HIFI -> {
                val enable = newValue as Boolean
                dirac.setHifiMode(if (enable) 1 else 0)
                if (dirac.isDiracEnabled) {
                    headsetType.isEnabled = !enable
                    preset.isEnabled = !enable
                }
            }
            PREF_PRESET -> dirac.setLevel(newValue as String)
            PREF_SCENE -> dirac.setScenario(newValue.toString().toInt())
            else -> return false
        }
        return true
    }

    private companion object {
        const val TAG = "DiracSettingsFragment"
        const val PREF_ENABLE = "dirac_enable"
        const val PREF_HEADSET = "dirac_headset_pref"
        const val PREF_HIFI = "dirac_hifi_pref"
        const val PREF_PRESET = "dirac_preset_pref"
        const val PREF_SCENE = "scenario_selection"
    }
}
