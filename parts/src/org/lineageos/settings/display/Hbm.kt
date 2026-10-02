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

package org.lineageos.settings.display

import android.content.Context
import android.provider.Settings
import androidx.preference.PreferenceManager
import org.lineageos.settings.utils.FileUtils

/** Manual high brightness mode, shared by the settings switch and the QS tile. */
object Hbm {
    const val KEY = "hbm"

    const val NODE =
        "/sys/devices/platform/soc/5e00000.qcom,mdss_mdp/drm/card0/card0-DSI-1/hbm"
    const val BACKLIGHT_NODE = "/sys/class/backlight/panel0-backlight/brightness"

    private const val LAST_BRIGHTNESS_KEY = "last_brightness"
    private const val DEFAULT_BRIGHTNESS = 128

    fun set(context: Context, enabled: Boolean) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val resolver = context.contentResolver
        if (enabled) {
            // Remember the current brightness so it can be restored later
            val current = Settings.System.getInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS, DEFAULT_BRIGHTNESS
            )
            prefs.edit().putInt(LAST_BRIGHTNESS_KEY, current).apply()

            FileUtils.writeLine(NODE, "1")
            FileUtils.writeLine(BACKLIGHT_NODE, "2047")
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 255)
        } else {
            FileUtils.writeLine(NODE, "0")

            val last = prefs.getInt(LAST_BRIGHTNESS_KEY, DEFAULT_BRIGHTNESS)
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, last)
        }
    }

    /**
     * Turns HBM off and clears the stored state, e.g. when DC dimming takes over. The panel
     * driver sends an HBM-off command and rewrites the backlight on every write to the
     * node, so it is only touched when HBM is really on.
     */
    fun forceOff(context: Context) {
        if (FileUtils.readOneLine(NODE) == "1") {
            FileUtils.writeLine(NODE, "0")
        }
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(KEY, false).apply()
    }
}
