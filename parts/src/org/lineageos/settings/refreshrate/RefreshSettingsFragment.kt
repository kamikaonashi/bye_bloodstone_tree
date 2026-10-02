/**
 * Copyright (C) 2020 The LineageOS Project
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
package org.lineageos.settings.refreshrate

import org.lineageos.settings.R
import org.lineageos.settings.perapp.PerAppFragment

class RefreshSettingsFragment : PerAppFragment() {
    private lateinit var refreshUtils: RefreshUtils

    override val layoutRes = R.layout.refresh_layout
    override val listItemRes = R.layout.refresh_list_item
    override val recyclerViewId = R.id.refresh_rv_view
    override val titleRes = R.string.refresh_title
    override val stateLabels = intArrayOf(
        R.string.refresh_default,
        R.string.refresh_standard,
        R.string.refresh_extreme,
        R.string.refresh_land
    )

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        refreshUtils = RefreshUtils(requireActivity())
        super.onCreate(savedInstanceState)
    }

    override fun stateIcon(state: Int) = when (state) {
        RefreshUtils.STATE_STANDARD, RefreshUtils.STATE_LAND -> R.drawable.ic_refresh_60
        RefreshUtils.STATE_EXTREME -> R.drawable.ic_refresh_120
        else -> R.drawable.ic_refresh_default
    }

    override fun getState(packageName: String) = refreshUtils.getStateForPackage(packageName)

    override fun setState(packageName: String, state: Int) =
        refreshUtils.writePackage(packageName, state)
}
