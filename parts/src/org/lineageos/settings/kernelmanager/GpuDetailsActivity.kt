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

import android.widget.TextView
import org.lineageos.settings.R

class GpuDetailsActivity : MetricDetailActivity() {
    private lateinit var statGovernor: TextView
    private lateinit var statTemp: TextView
    private lateinit var statPower: TextView

    override fun onDetailReady() {
        heroLabel.text = "GPU clock"
        graph.setGraphColor(color(R.color.km_gpu))
        graph.setUnit("MHz")

        addStat("Model").text = KernelManagerUtils.getGpuModel()
        statGovernor = addStat("Governor")
        statTemp = addStat("Temperature")
        statPower = addStat("Power level")

        bgExecutor.execute {
            val maxGpu = KernelManagerUtils.getGpuMaxFreq()
            val cached = KernelManagerUtils.getGpuCache()
            postToUi {
                graph.setMaxScale(maxGpu)
                if (cached.isNotEmpty()) graph.setDataPoints(cached)
            }
        }
    }

    override fun onBackgroundTick() {
        val freq = KernelManagerUtils.getGpuFreq()
        val load = KernelManagerUtils.getGpuBusyPercentage()
        val governor = KernelManagerUtils.getCurrentGpuGovernor()
        val temp = KernelManagerUtils.getGpuTemperature()
        val power = KernelManagerUtils.getGpuPowerLevelInfo()

        KernelManagerUtils.updateGpuCache(freq)

        postToUi {
            heroValue.text = String.format("%.0f MHz", freq / 1_000_000f)
            heroSub.text = "$load% load"
            graph.updateValue(freq)
            statGovernor.text = governor
            statTemp.text = temp
            statPower.text = power
        }

        scheduleNextTick(TICK_MS)
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}
