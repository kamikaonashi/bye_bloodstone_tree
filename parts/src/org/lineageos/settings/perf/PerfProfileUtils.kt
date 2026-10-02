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

import android.content.Context
import android.content.Intent
import android.os.UserHandle
import androidx.preference.PreferenceManager
import org.lineageos.settings.kernelmanager.KernelManagerUtils
import org.lineageos.settings.kernelmanager.KernelManagerUtils.Profile
import org.lineageos.settings.perapp.PackageBuckets

/** Per-app performance profiles, the governors are the ones of the Kernel Manager profile row. */
class PerfProfileUtils(context: Context) {
    private val buckets = PackageBuckets(
        PreferenceManager.getDefaultSharedPreferences(context),
        PERF_CONTROL, ":", listOf(PERF_BATTERY, PERF_BALANCED, PERF_PERFORMANCE)
    )

    /** 0 for apps that follow the system, otherwise the index in [PROFILES] plus one. */
    fun getStateForPackage(packageName: String): Int = buckets.bucketOf(packageName) + 1

    fun writePackage(packageName: String, state: Int) {
        buckets.assign(packageName, state - 1)
    }

    fun profileOf(state: Int): Profile? = PROFILES.getOrNull(state - 1)

    /** The governors before a profile was forced, null while nothing is overridden. */
    private var base: Pair<String, String>? = null

    /** Forces the profile of [state], or brings back the user's governors for state 0. */
    fun apply(state: Int) {
        val profile = profileOf(state)
        if (profile == null) {
            base?.let { (cpu, gpu) ->
                KernelManagerUtils.setCpuGovernor(cpu)
                KernelManagerUtils.setGpuGovernor(gpu)
            }
            base = null
            return
        }
        if (base == null) {
            base = KernelManagerUtils.getCurrentCpuGovernor() to
                KernelManagerUtils.getCurrentGpuGovernor()
        }
        KernelManagerUtils.applyProfile(profile)
    }

    companion object {
        const val STATE_DEFAULT = 0

        private val PROFILES = listOf(Profile.BATTERY, Profile.BALANCED, Profile.PERFORMANCE)

        private const val PERF_CONTROL = "perf_control"
        private const val PERF_BATTERY = "perf.battery="
        private const val PERF_BALANCED = "perf.balanced="
        private const val PERF_PERFORMANCE = "perf.performance="

        fun startService(context: Context) {
            context.startServiceAsUser(
                Intent(context, PerfProfileService::class.java), UserHandle.CURRENT
            )
        }
    }
}
