/*
* Copyright (C) 2016 The OmniROM Project
* Copyright (C) 2018-2021 crDroid Android Project
* Copyright (C) 2019-2022 Evolution X Project
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 2 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see <http://www.gnu.org/licenses/>.
*
*/
package org.lineageos.settings.display

import android.content.Context
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.SliderPreference
import org.lineageos.settings.R
import org.lineageos.settings.utils.FileUtils

class HBMFragment : SettingsBasePreferenceFragment(), Preference.OnPreferenceChangeListener {
    private lateinit var autoHbmSwitch: TwoStatePreference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.hbm_settings, rootKey)

        // HBM
        findPreference<TwoStatePreference>(KEY_HBM_SWITCH)!!
            .onPreferenceChangeListener = HBMModeSwitch(requireContext())

        // AutoHBM
        autoHbmSwitch = findPreference(KEY_AUTO_HBM_SWITCH)!!
        autoHbmSwitch.onPreferenceChangeListener = this
        autoHbmSwitch.isChecked = isAUTOHBMEnabled(requireContext())

        setUpSlider(KEY_AUTO_HBM_THRESHOLD, DEFAULT_THRESHOLD)
        setUpSlider(KEY_HBM_DISABLE_TIME, DEFAULT_DISABLE_TIME)
    }

    /** These are stored as strings, which AutoHBMService reads, so the slider does not persist itself. */
    private fun setUpSlider(key: String, default: Int) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
        findPreference<SliderPreference>(key)?.apply {
            value = prefs.getString(key, null)?.toIntOrNull() ?: default
            setOnPreferenceChangeListener { _, newValue ->
                prefs.edit().putString(key, (newValue as Int).toString()).apply()
                true
            }
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference !== autoHbmSwitch) {
            return false
        }
        PreferenceManager.getDefaultSharedPreferences(requireContext())
            .edit().putBoolean(KEY_AUTO_HBM_SWITCH, newValue as Boolean).commit()
        FileUtils.enableService(requireContext())
        return true
    }

    companion object {
        const val KEY_HBM_SWITCH = "hbm"
        const val KEY_AUTO_HBM_SWITCH = "auto_hbm"
        const val KEY_AUTO_HBM_THRESHOLD = "auto_hbm_threshold"
        const val KEY_HBM_DISABLE_TIME = "hbm_disable_time"
        const val DEFAULT_THRESHOLD = 20000
        const val DEFAULT_DISABLE_TIME = 1

        @JvmStatic
        fun isAUTOHBMEnabled(context: Context): Boolean =
            PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(KEY_AUTO_HBM_SWITCH, false)
    }
}
