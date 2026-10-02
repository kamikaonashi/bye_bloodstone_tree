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

package org.lineageos.settings.resolution

import android.os.Bundle
import androidx.preference.ListPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R

class SystemResolutionSettingsFragment : SettingsBasePreferenceFragment() {
    private lateinit var resolutionUtils: ResolutionUtils
    private lateinit var modePreference: ListPreference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.system_resolution_settings, rootKey)
        resolutionUtils = ResolutionUtils(requireActivity())

        modePreference = findPreference(KEY_MODE)!!
        val current = resolutionUtils.globalState.takeIf { it in modePreference.entryValues.indices } ?: 0
        modePreference.value = current.toString()
        updateSummary(current)

        modePreference.setOnPreferenceChangeListener { _, newValue ->
            val state = (newValue as String).toInt()
            if (resolutionUtils.globalState != state) {
                resolutionUtils.globalState = state
                updateSummary(state)
            }
            true
        }
    }

    private fun updateSummary(state: Int) {
        modePreference.summary = getString(
            R.string.system_resolution_summary, resolutionUtils.getResolutionString(state)
        )
    }

    private companion object {
        const val KEY_MODE = "system_resolution_mode"
    }
}
