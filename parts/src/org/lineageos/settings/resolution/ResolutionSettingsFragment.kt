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
import org.lineageos.settings.R
import org.lineageos.settings.perapp.PerAppFragment

class ResolutionSettingsFragment : PerAppFragment() {
    private lateinit var resolutionUtils: ResolutionUtils

    override val layoutRes = R.layout.resolution_layout
    override val listItemRes = R.layout.resolution_list_item
    override val recyclerViewId = R.id.resolution_rv_view
    override val titleRes = R.string.upscale_title
    override val stateLabels = intArrayOf(
        R.string.upscale_default,
        R.string.upscale_480p,
        R.string.upscale_540p,
        R.string.upscale_720p
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        resolutionUtils = ResolutionUtils(requireActivity())
        super.onCreate(savedInstanceState)
    }

    override fun stateIcon(state: Int) = when (state) {
        ResolutionUtils.STATE_480P -> R.drawable.ic_resolution_480
        ResolutionUtils.STATE_540P -> R.drawable.ic_resolution_540
        ResolutionUtils.STATE_720P -> R.drawable.ic_resolution_720
        else -> R.drawable.ic_resolution_default
    }

    override fun getState(packageName: String) = resolutionUtils.getStateForPackage(packageName)

    override fun setState(packageName: String, state: Int) =
        resolutionUtils.writePackage(packageName, state)
}
