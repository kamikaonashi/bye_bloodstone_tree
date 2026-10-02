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

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

class RamDetailsActivity : BaseMetricActivity() {
    private lateinit var graph: LiveGraphView
    private lateinit var txtUsage: TextView
    private lateinit var txtZram: TextView
    private lateinit var listContainer: LinearLayout

    override val layoutRes = R.layout.activity_ram_details

    override fun onViewsReady(root: View) {
        graph = root.findViewById(R.id.ram_detail_graph)
        txtUsage = root.findViewById(R.id.txt_ram_usage)
        txtZram = root.findViewById(R.id.txt_zram_info)
        listContainer = root.findViewById(R.id.ram_process_list_container)

        graph.setGraphColor("#00B0FF")
        graph.setUnit("GB")
        // "Used: X.XX GB / X.XX GB" below already shows this value
        graph.setShowLabel(false)

        bgExecutor.execute {
            val cached = KernelManagerUtils.getRamCache()
            if (cached.isNotEmpty()) postToUi { graph.setDataPoints(cached) }
        }

        bgExecutor.execute {
            val memTotal = KernelManagerUtils.getMemInfo()[0]
            postToUi { graph.setMaxScale(memTotal) }
        }
    }

    override fun onBackgroundTick() {
        val mem = KernelManagerUtils.getMemInfo()
        val zram = KernelManagerUtils.getZramMetrics()
        val apps = KernelManagerUtils.getRunningAppsByMemory(this)

        KernelManagerUtils.updateRamCache(mem[1].toFloat())

        postToUi {
            graph.updateValue(mem[1])
            txtUsage.text = String.format(
                "Used: %.2f GB / %.2f GB", mem[1] / 1_048_576.0, mem[0] / 1_048_576.0
            )
            txtZram.text = zram
            renderAppList(apps)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderAppList(apps: List<KernelManagerUtils.AppMemoryInfo>) {
        listContainer.removeAllViews()
        for (app in apps) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_metric_row, listContainer, false)
            row.findViewById<TextView>(R.id.metric_name).text = app.packageName
            row.findViewById<TextView>(R.id.metric_value).apply {
                text = if (app.memoryMb >= 1024) {
                    String.format("%.2f GB", app.memoryMb / 1024.0)
                } else {
                    String.format("%.0f MB", app.memoryMb)
                }
                setTextColor(getColor(android.R.color.holo_blue_light))
            }
            listContainer.addView(row)
        }
    }

    private companion object {
        const val TICK_MS = 3_000L
    }
}
