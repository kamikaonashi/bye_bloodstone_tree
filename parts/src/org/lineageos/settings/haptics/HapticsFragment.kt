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
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.preference.Preference
import androidx.preference.TwoStatePreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.SliderPreference
import org.lineageos.settings.R
import org.lineageos.settings.utils.FileUtils
import java.util.concurrent.Executors

class HapticsFragment : SettingsBasePreferenceFragment(), Preference.OnPreferenceChangeListener {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.haptics_settings, rootKey)

        val slider = findPreference<SliderPreference>(Haptics.KEY_STRENGTH)
        val switch = findPreference<TwoStatePreference>(Haptics.KEY_LEGACY_SWITCH)
        if (slider == null || switch == null) {
            Log.e(TAG, "Preferences not found")
            return
        }
        if (!FileUtils.fileExists(Haptics.NODE_HEAVY_MODE)) {
            Log.w(TAG, "sysfs node does not exist: ${Haptics.NODE_HEAVY_MODE}")
            slider.isVisible = false
            switch.isEnabled = false
            return
        }

        // The slider needs the extra time node, older kernels only know heavy mode on or off
        slider.isVisible = Haptics.supportsLevels
        switch.isVisible = !Haptics.supportsLevels

        val labels = resources.getStringArray(R.array.haptics_levels)
        slider.setLabelFormater { labels[it.toInt().coerceIn(0, labels.lastIndex)] }
        slider.value = Haptics.getLevel(requireContext())
        slider.onPreferenceChangeListener = this

        switch.isChecked = Haptics.getLevel(requireContext()) > Haptics.LEVEL_OFF
        switch.onPreferenceChangeListener = this
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val appContext = requireContext().applicationContext
        val level = when (preference.key) {
            Haptics.KEY_STRENGTH -> newValue as Int
            Haptics.KEY_LEGACY_SWITCH ->
                if (newValue as Boolean) Haptics.LEVEL_DEFAULT_HEAVY else Haptics.LEVEL_OFF
            else -> return false
        }

        executor.execute {
            Haptics.setLevel(appContext, level)
            // Let the user feel the new strength
            appContext.getSystemService(Vibrator::class.java)
                ?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        }
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private companion object {
        const val TAG = "HapticsSettings"
    }
}
