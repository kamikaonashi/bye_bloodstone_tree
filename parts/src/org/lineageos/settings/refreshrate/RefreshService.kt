/*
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

import org.lineageos.settings.perapp.ForegroundAppService

class RefreshService : ForegroundAppService() {
    private lateinit var refreshUtils: RefreshUtils

    override val tag = "RefreshService"

    override fun onCreate() {
        refreshUtils = RefreshUtils(this)
        super.onCreate()
    }

    override fun onForegroundApp(packageName: String, changed: Boolean) {
        val state = refreshUtils.getStateForPackage(packageName)

        if (!RefreshUtils.isAppInList) {
            refreshUtils.getOldRate()
        }
        if (changed) {
            refreshUtils.setRefreshRate(packageName)
        }
        if (state == RefreshUtils.STATE_LAND && RefreshUtils.isAppInList) {
            refreshUtils.checkOrientationAndSetRate()
        }
    }

    override fun onServiceDestroyed() = refreshUtils.cleanup()
}
