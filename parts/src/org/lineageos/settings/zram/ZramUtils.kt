/*
 * Copyright (C) 2025 The LineageOS Project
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

package org.lineageos.settings.zram

import android.content.Context
import android.os.SystemProperties
import android.util.Log
import android.widget.Toast
import androidx.preference.PreferenceManager
import org.lineageos.settings.R
import java.io.File
import java.io.IOException

class ZramUtils(private val context: Context) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    val currentZramSize: Int
        get() {
            // Try system property first
            val propValue = SystemProperties.get(ZRAM_PROP, "-1")
            if (propValue != "-1") {
                propValue.toIntOrNull()?.let { return it }
                Log.e(TAG, "Invalid ZRAM size in property: $propValue")
            }

            // Fall back to SharedPreferences, default to dynamic size
            return prefs.getString(PREF_ZRAM_SIZE, null)?.toIntOrNull() ?: -1
        }

    /** The algorithm the kernel is actually using, the one in brackets in the sysfs node. */
    val currentCompression: String
        get() = File(COMP_NODE).takeIf { it.exists() }?.readText()
            ?.let { Regex("\\[(.+?)]").find(it)?.groupValues?.get(1) }
            ?: SystemProperties.get(ZRAM_COMP_PROP, "lz4")

    val currentSwappiness: Int
        get() = SystemProperties.get(SWAPPINESS_PROP, "100").toIntOrNull()
            ?: prefs.getInt(PREF_SWAPPINESS, 60)

    fun setZramSize(size: Int) {
        if (size !in VALID_SIZES) {
            Log.w(TAG, "Invalid ZRAM size: $size")
            return
        }

        prefs.edit().putString(PREF_ZRAM_SIZE, size.toString()).apply()
        SystemProperties.set(ZRAM_PROP, size.toString())

        Toast.makeText(context, R.string.zram_change_applied, Toast.LENGTH_SHORT).show()
    }

    fun setCompressionAlgorithm(algorithm: String) {
        if (algorithm !in VALID_ALGORITHMS) {
            Log.w(TAG, "Invalid compression algorithm: $algorithm")
            return
        }

        prefs.edit().putString(PREF_ZRAM_COMP, algorithm).apply()
        SystemProperties.set(ZRAM_COMP_PROP, algorithm)
    }

    fun setSwappiness(value: Int) {
        if (value !in 0..200) {
            Log.w(TAG, "Invalid swappiness value: $value")
            return
        }

        prefs.edit().putInt(PREF_SWAPPINESS, value).apply()
        SystemProperties.set(SWAPPINESS_PROP, value.toString())

        // Apply immediately
        try {
            File(SWAPPINESS_NODE).writeText(value.toString())
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write to swappiness", e)
        }

        Toast.makeText(context, R.string.zram_change_applied, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val TAG = "ZramUtils"
        const val ZRAM_PROP = "persist.vendor.zram.size"
        const val ZRAM_COMP_PROP = "persist.vendor.zram.comp_algorithm"
        const val SWAPPINESS_PROP = "persist.vendor.vm.swappiness"
        const val COMP_NODE = "/sys/block/zram0/comp_algorithm"
        const val SWAPPINESS_NODE = "/proc/sys/vm/swappiness"
        const val PREF_ZRAM_SIZE = "zram_size"
        const val PREF_ZRAM_COMP = "zram_compression"
        const val PREF_SWAPPINESS = "swappiness"

        val VALID_SIZES = setOf(-1, 0, 2, 4, 8)
        val VALID_ALGORITHMS = setOf("lz4", "lzo", "lzo-rle", "zstd")
    }
}
