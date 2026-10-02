/*
 * Copyright (C) 2018 The LineageOS Project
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

package org.lineageos.settings.display

import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import org.lineageos.settings.hbm.Hbm
import org.lineageos.settings.utils.FileUtils

class DcDimmingSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.dcdimming_settings, rootKey)
        val dcDimming = findPreference<TwoStatePreference>(DcDimming.ENABLE_KEY)!!
        if (FileUtils.fileExists(DcDimming.NODE)) {
            dcDimming.isEnabled = true
            dcDimming.onPreferenceChangeListener = this
        } else {
            dcDimming.setSummary(R.string.dc_dimming_enable_summary_not_supported)
            dcDimming.isEnabled = false
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference.key == DcDimming.ENABLE_KEY) {
            val enabled = newValue as Boolean
            FileUtils.writeLine(DcDimming.NODE, if (enabled) "1" else "0")
            if (enabled) {
                // HBM and DC dimming are mutually exclusive
                Hbm.forceOff(requireContext())
            }
        }
        return true
    }
}
