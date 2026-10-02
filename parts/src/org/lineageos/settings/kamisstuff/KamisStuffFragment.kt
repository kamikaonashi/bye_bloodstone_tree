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

package org.lineageos.settings.kamisstuff

import android.content.Intent
import android.os.Bundle
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import org.lineageos.settings.corecontrol.CoreControlActivity
import org.lineageos.settings.fastcharge.FastChargeActivity
import org.lineageos.settings.kernelmanager.KernelManagerActivity
import org.lineageos.settings.perf.PerfProfileActivity
import org.lineageos.settings.zram.ZramActivity

class KamisStuffFragment : SettingsBasePreferenceFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.kamis_stuff_settings, rootKey)

        launchOnClick("core_control", CoreControlActivity::class.java)
        launchOnClick("fast_charge", FastChargeActivity::class.java)
        launchOnClick("zram", ZramActivity::class.java)
        launchOnClick("perf_profile", PerfProfileActivity::class.java)
        launchOnClick("kernel_manager", KernelManagerActivity::class.java)
    }

    private fun launchOnClick(key: String, activity: Class<*>) {
        findPreference<androidx.preference.Preference>(key)?.setOnPreferenceClickListener {
            startActivity(Intent(requireActivity(), activity))
            true
        }
    }
}
