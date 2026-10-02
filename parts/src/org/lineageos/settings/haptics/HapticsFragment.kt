/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.haptics

import android.os.Bundle
import android.util.Log
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors

class HapticsFragment : SettingsBasePreferenceFragment(), Preference.OnPreferenceChangeListener {
    private val executor = Executors.newSingleThreadExecutor()
    private var hapticsPref: TwoStatePreference? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.haptics_settings, rootKey)

        val pref = findPreference<TwoStatePreference>(PREF_ORIGINAL_HAPTICS)
        if (pref == null) {
            Log.e(TAG, "Preference not found: $PREF_ORIGINAL_HAPTICS")
            return
        }
        hapticsPref = pref
        pref.isChecked = isHeavyModeEnabled()
        pref.onPreferenceChangeListener = this
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference !== hapticsPref) return false

        val enableHeavyHaptics = newValue as Boolean
        executor.execute {
            try {
                FileOutputStream(SYSFS_HEAVY_MODE).use {
                    it.write((if (enableHeavyHaptics) "1" else "0").toByteArray())
                }
            } catch (e: IOException) {
                Log.e(TAG, "Failed to write to heavy_mode sysfs node", e)
            }
        }
        return true
    }

    private fun isHeavyModeEnabled(): Boolean {
        val file = File(SYSFS_HEAVY_MODE)
        if (!file.exists()) {
            Log.w(TAG, "sysfs node does not exist: $SYSFS_HEAVY_MODE")
            return false
        }
        return try {
            file.bufferedReader().use { it.readLine() }?.trim() == "1"
        } catch (e: IOException) {
            Log.e(TAG, "Failed to read heavy_mode sysfs node", e)
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private companion object {
        const val TAG = "HapticsSettings"
        const val PREF_ORIGINAL_HAPTICS = "original_haptics_pref"
        const val SYSFS_HEAVY_MODE = "/sys/class/leds/vibrator/heavy_mode"
    }
}
