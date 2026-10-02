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

import org.lineageos.settings.perapp.ForegroundAppService

class PerfProfileService : ForegroundAppService() {
    private lateinit var utils: PerfProfileUtils

    override val tag = "PerfProfileService"

    override fun onCreate() {
        utils = PerfProfileUtils(this)
        super.onCreate()
    }

    override fun onForegroundApp(packageName: String, changed: Boolean) {
        if (changed) {
            utils.apply(utils.getStateForPackage(packageName))
        }
    }

    override fun onServiceDestroyed() = utils.apply(PerfProfileUtils.STATE_DEFAULT)
}
