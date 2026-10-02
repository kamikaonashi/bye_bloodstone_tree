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
import android.widget.GridLayout
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

class CpuDetailsActivity : MetricDetailActivity() {
    private var cpuCount = 0
    private val coreGraphs = ArrayList<LiveGraphView>()
    private val coreFreqs = ArrayList<TextView>()
    private lateinit var statGovernor: TextView
    private lateinit var statTemp: TextView

    override fun onDetailReady() {
        heroLabel.text = "CPU utilization"
        graph.setGraphColor(color(R.color.km_cpu))
        graph.setMaxScale(100)
        graph.setUnit("%")

        addStat("Processor").text = KernelManagerUtils.getSoCName()
        statGovernor = addStat("Governor")
        statTemp = addStat("Temperature")
        addStat("Cache").text = KernelManagerUtils.getCpuCacheInfo().substringAfter(": ")

        cpuCount = KernelManagerUtils.getCpuCount()
        val grid = GridLayout(this).apply { columnCount = 2 }
        showExtra("Cores").addView(grid)
        repeat(cpuCount) { core ->
            val tile = LayoutInflater.from(this).inflate(R.layout.item_core_graph, grid, false)
            tile.findViewById<TextView>(R.id.core_label).text =
                "Core $core · " + if (core >= BIG_CORE_START) "Performance" else "Efficiency"
            coreFreqs += tile.findViewById<TextView>(R.id.core_freq)
            coreGraphs += tile.findViewById<LiveGraphView>(R.id.core_graph).apply {
                setCompact(true)
                setUnit("GHz")
                setGraphColor(
                    color(if (core >= BIG_CORE_START) R.color.km_cpu_alt else R.color.km_cpu)
                )
            }
            grid.addView(tile)
        }

        bgExecutor.execute {
            val history = (0 until cpuCount).map { KernelManagerUtils.getCpuCache(it) }
            val maxFreqs = (0 until cpuCount).map { KernelManagerUtils.getCpuMaxFreq(it) }
            postToUi {
                history.forEachIndexed { core, data -> coreGraphs[core].setDataPoints(data) }
                maxFreqs.forEachIndexed { core, max -> coreGraphs[core].setMaxScale(max) }
            }
        }
    }

    override fun onBackgroundTick() {
        val freqs = (0 until cpuCount).map { KernelManagerUtils.getCpuFreq(it) }
        val load = KernelManagerUtils.getSystemCpuUsage()
        val temp = KernelManagerUtils.getCpuTemperature()
        val governor = KernelManagerUtils.getCurrentCpuGovernor()
        val avgMhz = freqs.average() / 1000.0

        postToUi {
            heroValue.text = "$load%"
            heroSub.text = String.format("%.0f MHz average", avgMhz)
            graph.updateValue(load.toFloat())
            statGovernor.text = governor
            statTemp.text = temp
            freqs.forEachIndexed { core, freq ->
                coreGraphs.getOrNull(core)?.updateValue(freq)
                coreFreqs.getOrNull(core)?.text = String.format("%.0f MHz", freq / 1000f)
            }
        }

        scheduleNextTick(TICK_MS)
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val BIG_CORE_START = 6
    }
}
