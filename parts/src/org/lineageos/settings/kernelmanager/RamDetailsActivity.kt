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

import android.widget.LinearLayout
import android.widget.TextView
import org.lineageos.settings.R

class RamDetailsActivity : MetricDetailActivity() {
    private lateinit var statAvailable: TextView
    private lateinit var statZramPool: TextView
    private lateinit var statZramUsed: TextView
    private lateinit var statZramRatio: TextView
    private lateinit var appList: LinearLayout

    override fun onDetailReady() {
        heroLabel.text = "Memory in use"
        graph.setGraphColor(color(R.color.km_ram))
        graph.setUnit("GB")

        statAvailable = addStat("Available")
        statZramPool = addStat("ZRAM swap size")
        statZramUsed = addStat("ZRAM in use")
        statZramRatio = addStat("ZRAM compression")

        appList = showExtra("Top apps")

        bgExecutor.execute {
            val memTotal = KernelManagerUtils.getMemInfo()[0]
            val cached = KernelManagerUtils.getRamCache()
            postToUi {
                graph.setMaxScale(memTotal)
                if (cached.isNotEmpty()) graph.setDataPoints(cached)
            }
        }
    }

    override fun onBackgroundTick() {
        val mem = KernelManagerUtils.getMemInfo()
        val zram = KernelManagerUtils.getZramStats()
        val apps = KernelManagerUtils.getRunningAppsByMemory(this)

        KernelManagerUtils.updateRamCache(mem[1].toFloat())

        postToUi {
            val usedPct = if (mem[0] > 0) (mem[1] * 100 / mem[0]).toInt() else 0
            heroValue.text = String.format("%.1f GB", mem[1] / 1_048_576.0)
            heroSub.text = String.format("%d%% of %.1f GB", usedPct, mem[0] / 1_048_576.0)
            graph.updateValue(mem[1])
            statAvailable.text = String.format("%.1f GB", mem[2] / 1_048_576.0)
            statZramPool.text = "${zram.diskMb} MB"
            statZramUsed.text = "${zram.usedMb} MB"
            statZramRatio.text = if (zram.compressedMb in 1 until zram.origMb) {
                String.format("%.1f : 1", zram.origMb.toFloat() / zram.compressedMb)
            } else {
                "—"
            }
            renderApps(apps)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderApps(apps: List<KernelManagerUtils.AppMemoryInfo>) {
        appList.removeAllViews()
        val top = apps.maxOfOrNull { it.memoryMb } ?: return
        for (app in apps) {
            addBarRow(
                appList,
                app.packageName,
                if (app.memoryMb >= 1024) String.format("%.2f GB", app.memoryMb / 1024.0)
                else String.format("%.0f MB", app.memoryMb),
                color(R.color.km_ram),
                (app.memoryMb / top * 100).toInt()
            )
        }
    }

    private companion object {
        const val TICK_MS = 3_000L
    }
}
