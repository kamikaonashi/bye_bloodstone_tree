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

package org.lineageos.settings.haptics

import android.content.Context
import androidx.preference.PreferenceManager
import org.lineageos.settings.utils.FileUtils

/**
 * The vibrator driver can only switch on and off, so the strength is faked by playing longer:
 * heavy mode adds [EXTRA_MS_PER_LEVEL] ms per level to every vibration.
 */
object Haptics {
    const val LEVEL_OFF = 0
    const val MAX_LEVEL = 5

    /** Same as the old fixed heavy mode, which added 40 ms. */
    const val LEVEL_DEFAULT_HEAVY = 2

    private const val EXTRA_MS_PER_LEVEL = 20

    const val NODE_HEAVY_MODE = "/sys/class/leds/vibrator/heavy_mode"
    private const val NODE_EXTRA_MS = "/sys/class/leds/vibrator/heavy_extra_ms"

    /** Legacy switch from before there were levels. */
    const val KEY_LEGACY_SWITCH = "original_haptics_pref"
    const val KEY_STRENGTH = "haptics_strength"

    /** Kernels without the extra time node only have heavy mode on or off. */
    val supportsLevels get() = FileUtils.fileExists(NODE_EXTRA_MS)

    fun getLevel(context: Context): Int {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (prefs.contains(KEY_STRENGTH)) {
            return prefs.getInt(KEY_STRENGTH, LEVEL_OFF).coerceIn(LEVEL_OFF, MAX_LEVEL)
        }
        return if (prefs.getBoolean(KEY_LEGACY_SWITCH, false)) LEVEL_DEFAULT_HEAVY else LEVEL_OFF
    }

    fun setLevel(context: Context, level: Int) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putInt(KEY_STRENGTH, level).putBoolean(KEY_LEGACY_SWITCH, level > LEVEL_OFF).apply()
        apply(level)
    }

    /** Writes the level to the driver, also used at boot as the node resets. */
    fun apply(level: Int) {
        if (level > LEVEL_OFF && supportsLevels) {
            FileUtils.writeLine(NODE_EXTRA_MS, (level * EXTRA_MS_PER_LEVEL).toString())
        }
        FileUtils.writeLine(NODE_HEAVY_MODE, if (level > LEVEL_OFF) "1" else "0")
    }

    fun applySaved(context: Context) = apply(getLevel(context))
}
