/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.lineageos.settings.R
import kotlin.math.min

/**
 * Reads the entries of /sys/class/wakeup, the debugfs-free wakeup-source class, to
 * show which subsystems have kept the device from suspending, and for how long
 * since boot. This works without CONFIG_DEBUG_FS, which is commonly locked
 * down or absent on production kernels.
 *
 * Refreshed on a slow interval since wakeup source stats accumulate gradually.
 */
class WakeLockDetailsActivity : BaseMetricActivity() {
    private lateinit var txtUptime: TextView
    private lateinit var txtEmpty: TextView
    private lateinit var listContainer: LinearLayout

    override val layoutRes = R.layout.activity_wakelock_details

    override fun onViewsReady(root: View) {
        txtUptime = root.findViewById(R.id.txt_uptime)
        txtEmpty = root.findViewById(R.id.txt_wakeup_empty)
        listContainer = root.findViewById(R.id.wakeup_list_container)
    }

    override fun onBackgroundTick() {
        val uptimeMs = KernelManagerUtils.getUptimeMs()
        val sources = KernelManagerUtils.getWakeupSources()

        postToUi {
            txtUptime.text = "Uptime: " + formatDuration(uptimeMs)
            renderSources(sources, uptimeMs)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderSources(sources: List<KernelManagerUtils.WakeupSourceInfo>, uptimeMs: Long) {
        listContainer.removeAllViews()

        txtEmpty.visibility = if (sources.isEmpty()) View.VISIBLE else View.GONE
        for (src in sources) {
            val row = LayoutInflater.from(this)
                .inflate(R.layout.item_wakeup_row, listContainer, false)

            val pct = if (uptimeMs > 0) min(100L, src.totalTimeMs * 100L / uptimeMs).toInt() else 0
            val color = severityColor(pct)

            row.findViewById<TextView>(R.id.wakeup_name).text = src.name
            row.findViewById<TextView>(R.id.wakeup_total_time).apply {
                text = formatDuration(src.totalTimeMs)
                setTextColor(color)
            }
            row.findViewById<ProgressBar>(R.id.wakeup_progress).apply {
                max = 100
                progress = pct
                progressDrawable.setTint(color)
            }
            row.findViewById<TextView>(R.id.wakeup_detail).text = String.format(
                "%d%% of uptime  ·  %d wakes  ·  %d activations  ·  longest %s",
                pct, src.wakeupCount, src.activeCount, formatDuration(src.maxTimeMs)
            )

            listContainer.addView(row)
        }
    }

    /** "2h 14m" / "14m 32s" / "32s" depending on scale. */
    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = totalSeconds % 3600 / 60
        val seconds = totalSeconds % 60
        return when {
            hours > 0 -> String.format("%dh %dm", hours, minutes)
            minutes > 0 -> String.format("%dm %ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    private fun severityColor(pct: Int) = Color.parseColor(
        when {
            pct >= 20 -> "#FF5252" // heavy, worth investigating
            pct >= 5 -> "#FF9100" // moderate
            else -> "#00E676" // light, normal
        }
    )

    private companion object {
        const val TICK_MS = 10_000L
    }
}
