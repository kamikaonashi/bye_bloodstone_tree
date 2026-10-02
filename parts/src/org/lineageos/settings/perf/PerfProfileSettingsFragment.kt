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

package org.lineageos.settings.perf

import android.os.Bundle
import org.lineageos.settings.R
import org.lineageos.settings.perapp.PerAppFragment

class PerfProfileSettingsFragment : PerAppFragment() {
    private lateinit var utils: PerfProfileUtils

    override val titleRes = R.string.perf_title
    override val stateLabels = intArrayOf(
        R.string.perf_default,
        R.string.perf_battery,
        R.string.perf_balanced,
        R.string.perf_performance
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        utils = PerfProfileUtils(requireActivity())
        super.onCreate(savedInstanceState)
    }

    override fun stateIcon(state: Int) = when (state) {
        1 -> R.drawable.ic_perf_battery
        2 -> R.drawable.ic_perf_balanced
        3 -> R.drawable.ic_perf_performance
        else -> R.drawable.ic_perf_default
    }

    override fun getState(packageName: String) = utils.getStateForPackage(packageName)

    override fun setState(packageName: String, state: Int) =
        utils.writePackage(packageName, state)
}
