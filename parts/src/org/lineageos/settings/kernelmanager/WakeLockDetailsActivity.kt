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

import android.view.View
import android.widget.LinearLayout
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
class WakeLockDetailsActivity : MetricDetailActivity() {
    private lateinit var statUptime: TextView
    private lateinit var statSources: TextView
    private lateinit var sourceList: LinearLayout

    override fun onDetailReady() {
        heroLabel.text = "Longest awake source"
        graph.visibility = View.GONE
        statUptime = addStat("Uptime")
        statSources = addStat("Sources that were active")
        sourceList = showExtra("Wakeup sources")
        setFootnote(
            "Sources are sorted by how long they kept the device from suspending since boot. " +
                "One with a large share of uptime is the first place to look for unexplained drain."
        )
    }

    override fun onBackgroundTick() {
        val uptimeMs = KernelManagerUtils.getUptimeMs()
        val sources = KernelManagerUtils.getWakeupSources()

        postToUi {
            val top = sources.firstOrNull()
            heroValue.text = top?.let { formatDuration(it.totalTimeMs) } ?: "—"
            heroSub.text = top?.name ?: "No wakeup source has been active"
            statUptime.text = formatDuration(uptimeMs)
            statSources.text = sources.size.toString()
            renderSources(sources, uptimeMs)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderSources(sources: List<KernelManagerUtils.WakeupSourceInfo>, uptimeMs: Long) {
        sourceList.removeAllViews()
        for (src in sources) {
            val pct = if (uptimeMs > 0) min(100L, src.totalTimeMs * 100L / uptimeMs).toInt() else 0
            addBarRow(
                sourceList,
                src.name,
                formatDuration(src.totalTimeMs),
                color(
                    when {
                        pct >= 20 -> R.color.km_bad
                        pct >= 5 -> R.color.km_warn
                        else -> R.color.km_good
                    }
                ),
                pct,
                String.format(
                    "%d%% of uptime  ·  %d wakes  ·  %d activations  ·  longest %s",
                    pct, src.wakeupCount, src.activeCount, formatDuration(src.maxTimeMs)
                )
            )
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

    private companion object {
        const val TICK_MS = 10_000L
    }
}
