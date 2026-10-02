/*
 * Copyright (C) 2026 KamiKaonashi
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

package org.lineageos.settings.speaker

import android.app.AlertDialog
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemProperties
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import java.util.concurrent.Executors

class StereoSpeakerFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var stereoSpeakerPref: TwoStatePreference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.stereo_speaker_settings, rootKey)

        stereoSpeakerPref = findPreference(PREF_STEREO_SPEAKER)!!
        stereoSpeakerPref.isChecked = SystemProperties.getBoolean(PROP_STEREO_SPEAKER, false)
        stereoSpeakerPref.onPreferenceChangeListener = this
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        if (preference !== stereoSpeakerPref) return false

        if (newValue as Boolean) {
            AlertDialog.Builder(context)
                .setTitle(R.string.stereo_speaker_warning_title)
                .setMessage(R.string.stereo_speaker_warning_message)
                .setPositiveButton(R.string.stereo_speaker_warning_enable) { _, _ ->
                    applyAndPromptRestart(true)
                }
                .setNegativeButton(android.R.string.cancel) { _, _ ->
                    stereoSpeakerPref.isChecked = false
                }
                .setCancelable(false)
                .show()
            return false
        }
        applyAndPromptRestart(false)
        return true
    }

    private fun applyAndPromptRestart(enabled: Boolean) {
        executor.execute {
            SystemProperties.set(PROP_STEREO_SPEAKER, if (enabled) "1" else "0")
        }
        stereoSpeakerPref.isChecked = enabled

        AlertDialog.Builder(context)
            .setTitle(R.string.stereo_speaker_restart_title)
            .setMessage(R.string.stereo_speaker_restart_message)
            .setPositiveButton(R.string.stereo_speaker_restart_now) { _, _ ->
                requireContext().getSystemService(PowerManager::class.java).reboot(null)
            }
            .setNegativeButton(R.string.stereo_speaker_restart_later, null)
            .setCancelable(false)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private companion object {
        const val PREF_STEREO_SPEAKER = "stereo_speaker_pref"
        const val PROP_STEREO_SPEAKER = "persist.sys.stereo_speaker"
    }
}
