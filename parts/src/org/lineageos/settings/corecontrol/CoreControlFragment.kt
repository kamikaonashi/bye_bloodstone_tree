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

package org.lineageos.settings.corecontrol

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import java.io.File

class CoreControlFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val corePrefs = arrayOfNulls<TwoStatePreference>(NUM_CORES)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.core_control_settings, rootKey)

        for (i in 0 until NUM_CORES) {
            corePrefs[i] = findPreference<TwoStatePreference>("core_$i")?.apply {
                onPreferenceChangeListener = this@CoreControlFragment
                isChecked = isCoreOnline(i)
            }
        }
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val core = corePrefs.indexOfFirst { it === preference }
        if (core < 0) return false

        val requestedState = newValue as Boolean
        if (!requestedState && !canOffline(core)) {
            Toast.makeText(
                context, "At least 2 little cores must remain online", Toast.LENGTH_SHORT
            ).show()
            return false
        }
        writeFile(onlineNode(core), if (requestedState) "1" else "0")
        return true
    }

    private fun onlineNode(core: Int) = "/sys/devices/system/cpu/cpu$core/online"

    private fun isCoreOnline(core: Int) =
        File(onlineNode(core)).exists() && readFile(onlineNode(core)) == "1"

    private fun canOffline(core: Int): Boolean {
        if (core !in LITTLE_CORES) return true
        return LITTLE_CORES.count { it != core && isCoreOnline(it) } >= 2
    }

    private fun readFile(path: String) = try {
        File(path).readText().trim()
    } catch (e: Exception) {
        Log.e(TAG, "Failed to read $path", e)
        ""
    }

    private fun writeFile(path: String, value: String) {
        try {
            File(path).writeText(value)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write $path", e)
        }
    }

    private companion object {
        const val TAG = "CoreControlFragment"
        const val NUM_CORES = 8
        val LITTLE_CORES = 0..5
    }
}
