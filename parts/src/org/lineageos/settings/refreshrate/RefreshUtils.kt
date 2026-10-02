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

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.UserHandle
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.preference.PreferenceManager
import org.lineageos.settings.perapp.PackageBuckets

class RefreshUtils(private val context: Context) {
    private val buckets = PackageBuckets(
        PreferenceManager.getDefaultSharedPreferences(context),
        REFRESH_CONTROL, ":", listOf(REFRESH_STANDARD, REFRESH_EXTREME, REFRESH_LAND)
    )

    private var orientationListener: OrientationEventListener? = null
    private var isLandscape = false

    fun cleanup() {
        orientationListener?.disable()
        orientationListener = null
    }

    /** Remembers the user's own rates so they can be restored for apps that are not listed. */
    fun getOldRate() {
        defaultMaxRate = getRate(KEY_PEAK_REFRESH_RATE)
        defaultMinRate = getRate(KEY_MIN_REFRESH_RATE)
    }

    private fun getRate(key: String) =
        Settings.System.getFloat(context.contentResolver, key, REFRESH_STATE_DEFAULT)

    private fun putRates(minRate: Float, maxRate: Float) {
        Settings.System.putFloat(context.contentResolver, KEY_MIN_REFRESH_RATE, minRate)
        Settings.System.putFloat(context.contentResolver, KEY_PEAK_REFRESH_RATE, maxRate)
    }

    private fun initializeOrientationListener() {
        orientationListener?.disable()

        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return

                val landscape = context.resources.configuration.orientation ==
                    Configuration.ORIENTATION_LANDSCAPE
                if (landscape != isLandscape) {
                    isLandscape = landscape
                    val maxRate =
                        if (landscape && isAppInList) REFRESH_STATE_LAND else REFRESH_STATE_EXTREME
                    putRates(minOf(defaultMinRate, maxRate), maxRate)
                }
            }
        }
        orientationListener = listener

        if (listener.canDetectOrientation()) {
            listener.enable()
        } else {
            listener.disable()
        }
    }

    fun checkOrientationAndSetRate() {
        if (!isAppInList) return
        val landscape = context.resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        val rate = if (landscape) REFRESH_STATE_LAND else REFRESH_STATE_EXTREME
        putRates(rate, rate)
    }

    fun writePackage(packageName: String, state: Int) {
        buckets.assign(packageName, state - 1)
    }

    fun getStateForPackage(packageName: String): Int = buckets.bucketOf(packageName) + 1

    fun setRefreshRate(packageName: String) {
        var maxRate = defaultMaxRate
        isAppInList = true

        when (getStateForPackage(packageName)) {
            STATE_STANDARD -> maxRate = REFRESH_STATE_STANDARD
            STATE_EXTREME -> maxRate = REFRESH_STATE_EXTREME
            STATE_LAND -> {
                initializeOrientationListener()
                return
            }
            else -> isAppInList = false
        }
        putRates(defaultMinRate, maxRate)
    }

    companion object {
        const val STATE_DEFAULT = 0
        const val STATE_STANDARD = 1
        const val STATE_EXTREME = 2
        const val STATE_LAND = 3

        private const val REFRESH_CONTROL = "refresh_control"
        private const val KEY_PEAK_REFRESH_RATE = "peak_refresh_rate"
        private const val KEY_MIN_REFRESH_RATE = "min_refresh_rate"

        private const val REFRESH_STATE_DEFAULT = 120f
        private const val REFRESH_STATE_STANDARD = 60f
        private const val REFRESH_STATE_EXTREME = 120f
        private const val REFRESH_STATE_LAND = 60f

        private const val REFRESH_STANDARD = "refresh.standard="
        private const val REFRESH_EXTREME = "refresh.extreme="
        private const val REFRESH_LAND = "refresh.land="

        // Shared between the service and the settings, like the rates themselves
        @Volatile
        var isAppInList = false
            private set
        private var defaultMaxRate = 0f
        private var defaultMinRate = 0f

        fun startService(context: Context) {
            context.startServiceAsUser(
                Intent(context, RefreshService::class.java), UserHandle.CURRENT
            )
        }
    }
}
