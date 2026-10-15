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

package org.lineageos.settings.perapp

import android.content.SharedPreferences

/**
 * Stores which packages belong to which bucket in a single preference string.
 *
 * The format is `<label>pkg1,pkg2,<separator><label>pkg3,...`, one entry per
 * bucket, and is what earlier versions of the refresh rate and
 * performance settings already persisted.
 */
class PackageBuckets(
    private val prefs: SharedPreferences,
    private val key: String,
    private val separator: String,
    private val labels: List<String>
) {
    /** Returns the bucket [packageName] is in, or -1 if it is in none. */
    fun bucketOf(packageName: String): Int = load().indexOfFirst { packageName in it }

    /** Moves [packageName] into [bucket], or out of all buckets for -1. */
    fun assign(packageName: String, bucket: Int) {
        val buckets = load()
        buckets.forEach { it.remove(packageName) }
        buckets.getOrNull(bucket)?.add(packageName)
        prefs.edit().putString(key, serialize(buckets)).apply()
    }

    private fun load(): List<MutableList<String>> {
        val parts = prefs.getString(key, null).orEmpty().split(separator)
        return labels.mapIndexed { i, label ->
            parts.getOrNull(i).orEmpty().removePrefix(label)
                .split(",").filter { it.isNotEmpty() }.toMutableList()
        }
    }

    private fun serialize(buckets: List<List<String>>) =
        buckets.mapIndexed { i, pkgs -> labels[i] + pkgs.joinToString("") { "$it," } }
            .joinToString(separator)
}
