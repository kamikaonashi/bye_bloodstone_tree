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
import android.widget.GridLayout
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

class CpuDetailsActivity : BaseMetricActivity() {
    private var cpuCount = 0
    private val graphs = ArrayList<LiveGraphView>()
    private val labels = ArrayList<TextView>()
    private lateinit var txtThermal: TextView

    override val layoutRes = R.layout.activity_cpu_details

    override fun onViewsReady(root: View) {
        txtThermal = root.findViewById(R.id.txt_thermal_metrics)
        root.findViewById<TextView>(R.id.txt_soc_info).text =
            "SoC: " + KernelManagerUtils.getSoCName()
        root.findViewById<TextView>(R.id.txt_cache_info).text = KernelManagerUtils.getCpuCacheInfo()

        cpuCount = KernelManagerUtils.getCpuCount()

        val grid = root.findViewById<GridLayout>(R.id.cpu_graph_grid)
        for (i in 0 until cpuCount) {
            val card = LayoutInflater.from(this).inflate(R.layout.item_core_graph, grid, false)
            graphs += card.findViewById<LiveGraphView>(R.id.core_graph_view).apply {
                setGraphColor(if (i >= GOLD_CORE_START) "#00B0FF" else "#00E676")
                setUnit("GHz")
                // The "Core N: XXX MHz" label below each graph already shows this value
                setShowLabel(false)
            }
            labels += card.findViewById<TextView>(R.id.core_label_text)
            grid.addView(card)
        }

        bgExecutor.execute {
            val history = (0 until cpuCount).map { KernelManagerUtils.getCpuCache(it) }
            postToUi {
                history.forEachIndexed { core, data -> graphs[core].setDataPoints(data) }
            }
        }

        bgExecutor.execute {
            val maxFreqs = (0 until cpuCount).map { KernelManagerUtils.getCpuMaxFreq(it) }
            postToUi { maxFreqs.forEachIndexed { core, max -> graphs[core].setMaxScale(max) } }
        }
    }

    override fun onBackgroundTick() {
        val freqs = (0 until cpuCount).map { KernelManagerUtils.getCpuFreq(it) }
        val temp = KernelManagerUtils.getCpuTemperature()

        postToUi {
            freqs.forEachIndexed { core, freq ->
                graphs.getOrNull(core)?.updateValue(freq)
                labels.getOrNull(core)?.text = String.format("Core %d: %.0f MHz", core, freq / 1000f)
            }
            txtThermal.text = "CPU Temp: $temp"
        }

        scheduleNextTick(TICK_MS)
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val GOLD_CORE_START = 6
    }
}
