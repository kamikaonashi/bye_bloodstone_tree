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

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.RemoteException
import android.os.UserHandle
import android.view.Display
import android.view.WindowManagerGlobal
import androidx.preference.PreferenceManager
import org.lineageos.settings.perapp.PackageBuckets
import kotlin.math.max
import kotlin.math.roundToInt

class ResolutionUtils(context: Context) {
    private class Config(val width: Int, val height: Int, val density: Int)

    private val context = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(this.context)
    private val buckets = PackageBuckets(
        prefs, RESOLUTION_CONTROL, ";", listOf(RESOLUTION_480P, RESOLUTION_540P, RESOLUTION_720P)
    )

    private val windowManager get() = WindowManagerGlobal.getWindowManagerService()!!

    // Native baselines from physical mode and initial density
    private val stockWidth: Int
    private val stockHeight: Int
    private val initialDensity: Int

    private val configs: List<Config>

    // State tracking to prevent aggressive resets
    private var currentState = STATE_DEFAULT
    private var savedUserDensity = -1

    init {
        val mode = this.context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY).mode // physical/native mode
        stockWidth = mode.physicalWidth
        stockHeight = mode.physicalHeight
        initialDensity = try {
            windowManager.getInitialDisplayDensity(Display.DEFAULT_DISPLAY)
        } catch (e: RemoteException) {
            FALLBACK_DENSITY
        }

        // Scale by target width, keep the native aspect ratio and scale the DPI proportionally
        configs = listOf(Config(stockWidth, stockHeight, initialDensity)) +
            TARGET_WIDTHS.map { width ->
                val scale = width.toFloat() / stockWidth
                Config(
                    width,
                    max(1, (stockHeight * scale).roundToInt()),
                    max(MIN_DENSITY, (initialDensity * scale).roundToInt())
                )
            }
    }

    // ----- System-wide baseline -----

    var globalState: Int
        get() = prefs.getInt(RESOLUTION_GLOBAL_STATE, STATE_DEFAULT)
        set(state) {
            val valid = if (state in configs.indices) state else STATE_DEFAULT
            prefs.edit().putInt(RESOLUTION_GLOBAL_STATE, valid).apply()
            applyBaselineFromGlobal()
        }

    fun applyBaselineFromGlobal() = applyResolution(globalState)

    // ----- Per-app list management -----

    fun writePackage(packageName: String, state: Int) {
        buckets.assign(packageName, state - 1)
    }

    fun getStateForPackage(packageName: String): Int = buckets.bucketOf(packageName) + 1

    /** Applies the resolution of an app, or the system baseline if it is not listed. */
    fun setResolution(packageName: String) {
        val state = getStateForPackage(packageName)
        isAppInList = state != STATE_DEFAULT
        applyResolution(if (isAppInList) state else globalState)
    }

    // ----- Low-level application -----

    private fun applyResolution(newState: Int) {
        if (newState == currentState) return

        val config = configs[newState]
        try {
            val wm = windowManager
            if (newState != STATE_DEFAULT) {
                if (currentState == STATE_DEFAULT) {
                    // Save the user's current density before changing it. This is the
                    // density stored in the persistent settings.
                    savedUserDensity = wm.getBaseDisplayDensity(Display.DEFAULT_DISPLAY)
                }
                wm.setForcedDisplaySize(Display.DEFAULT_DISPLAY, config.width, config.height)
                wm.setForcedDisplayDensityForUser(
                    Display.DEFAULT_DISPLAY, config.density, UserHandle.USER_CURRENT
                )
            } else {
                wm.clearForcedDisplaySize(Display.DEFAULT_DISPLAY)
                if (savedUserDensity != -1) {
                    wm.setForcedDisplayDensityForUser(
                        Display.DEFAULT_DISPLAY, savedUserDensity, UserHandle.USER_CURRENT
                    )
                    savedUserDensity = -1
                } else {
                    wm.clearForcedDisplayDensityForUser(
                        Display.DEFAULT_DISPLAY, UserHandle.USER_CURRENT
                    )
                }
            }
            currentState = newState
        } catch (e: RemoteException) {
            // Swallow to avoid crashes
        }
    }

    fun getResolutionString(state: Int): String {
        val config = configs.getOrNull(state)
        return if (config != null) "${config.width}x${config.height}" else "${stockWidth}x$stockHeight"
    }

    companion object {
        const val STATE_DEFAULT = 0
        const val STATE_480P = 1
        const val STATE_540P = 2
        const val STATE_720P = 3

        // Per-app list buckets
        private const val RESOLUTION_CONTROL = "resolutioncontrol"
        private const val RESOLUTION_480P = "resolution.480p"
        private const val RESOLUTION_540P = "resolution.540p"
        private const val RESOLUTION_720P = "resolution.720p"

        // System-wide baseline state
        private const val RESOLUTION_GLOBAL_STATE = "resolution.global_state"

        private val TARGET_WIDTHS = listOf(480, 540, 720)
        private const val FALLBACK_DENSITY = 440
        private const val MIN_DENSITY = 120

        @Volatile
        var isAppInList = false
            private set

        fun startService(context: Context) {
            // Apply the baseline early at boot so home/lock honor it before the first app focus event
            ResolutionUtils(context).applyBaselineFromGlobal()
            context.startServiceAsUser(
                Intent(context, ResolutionService::class.java), UserHandle.CURRENT
            )
        }
    }
}
