/*
 * Copyright (C) 2025 The LineageOS Project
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

package org.lineageos.settings.zram

import android.app.AlertDialog
import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import org.lineageos.settings.widget.CustomSeekBarPreference

class ZramSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var zramUtils: ZramUtils
    private var zramSizePreference: ListPreference? = null
    private var zramCompressionPreference: ListPreference? = null
    private var swappinessPreference: CustomSeekBarPreference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.zram_settings, rootKey)
        zramUtils = ZramUtils(requireActivity())

        zramSizePreference = findPreference<ListPreference>(KEY_ZRAM_SIZE)?.apply {
            val currentSize = zramUtils.currentZramSize
            value = currentSize.toString()
            updateSizeSummary(currentSize)
            onPreferenceChangeListener = this@ZramSettingsFragment
        }

        zramCompressionPreference = findPreference<ListPreference>(KEY_ZRAM_COMPRESSION)?.apply {
            val currentComp = zramUtils.currentCompression
            value = currentComp
            summary = currentComp
            onPreferenceChangeListener = this@ZramSettingsFragment
        }

        swappinessPreference = findPreference<CustomSeekBarPreference>(KEY_SWAPPINESS)?.apply {
            val currentSwappiness = zramUtils.currentSwappiness
            setValue(currentSwappiness)
            onPreferenceChangeListener = this@ZramSettingsFragment
            updateSwappinessSummary(currentSwappiness)
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        when (preference.key) {
            KEY_ZRAM_SIZE -> {
                val size = (newValue as String).toIntOrNull() ?: return false
                zramUtils.setZramSize(size)
                updateSizeSummary(size)
                showRebootRecommended()
            }
            KEY_ZRAM_COMPRESSION -> {
                val algorithm = newValue as String
                zramUtils.setCompressionAlgorithm(algorithm)
                zramCompressionPreference?.summary = algorithm
                showRebootRecommended()
            }
            KEY_SWAPPINESS -> {
                val value = newValue as Int
                zramUtils.setSwappiness(value)
                updateSwappinessSummary(value)
            }
            else -> return false
        }
        return true
    }

    private fun showRebootRecommended() {
        AlertDialog.Builder(requireActivity())
            .setMessage(R.string.zram_reboot_recommended)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun updateSizeSummary(value: Int) {
        zramSizePreference?.summary = getString(
            when (value) {
                0 -> R.string.zram_disabled
                2 -> R.string.zram_size_2gb
                4 -> R.string.zram_size_4gb
                8 -> R.string.zram_size_8gb
                else -> R.string.zram_size_dynamic
            }
        )
    }

    private fun updateSwappinessSummary(value: Int) {
        swappinessPreference?.summary = getString(R.string.swappiness_value, value)
    }

    private companion object {
        const val KEY_ZRAM_SIZE = "zram_size"
        const val KEY_ZRAM_COMPRESSION = "zram_compression"
        const val KEY_SWAPPINESS = "swappiness"
    }
}
