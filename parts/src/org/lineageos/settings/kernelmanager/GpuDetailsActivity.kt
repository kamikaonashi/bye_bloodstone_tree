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
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

class GpuDetailsActivity : BaseMetricActivity() {
    private lateinit var graph: LiveGraphView
    private lateinit var txtGov: TextView
    private lateinit var txtFreq: TextView
    private lateinit var txtLoad: TextView
    private lateinit var txtThermal: TextView
    private lateinit var txtResets: TextView
    private lateinit var txtPowerLevel: TextView

    override val layoutRes = R.layout.activity_gpu_details

    override fun onViewsReady(root: View) {
        graph = root.findViewById(R.id.gpu_graph_view)
        txtGov = root.findViewById(R.id.txt_gpu_governor)
        txtFreq = root.findViewById(R.id.txt_gpu_freq)
        txtLoad = root.findViewById(R.id.txt_gpu_load)
        txtThermal = root.findViewById(R.id.txt_gpu_thermal)
        txtResets = root.findViewById(R.id.txt_gpu_resets)
        txtPowerLevel = root.findViewById(R.id.txt_gpu_pwrlevel)

        root.findViewById<TextView>(R.id.txt_gpu_model).text =
            "Model: " + KernelManagerUtils.getGpuModel()
        root.findViewById<TextView>(R.id.txt_gpu_freq_table).text =
            "Available Frequencies:\n" + KernelManagerUtils.getGpuFreqTable()

        graph.setGraphColor("#D500F9")
        graph.setUnit("MHz")
        // "Current Clock: XXX MHz" below already shows this value
        graph.setShowLabel(false)

        bgExecutor.execute {
            val maxGpu = KernelManagerUtils.getGpuMaxFreq()
            postToUi { graph.setMaxScale(maxGpu) }
        }

        bgExecutor.execute {
            val cached = KernelManagerUtils.getGpuCache()
            if (cached.isNotEmpty()) postToUi { graph.setDataPoints(cached) }
        }
    }

    override fun onBackgroundTick() {
        val freq = KernelManagerUtils.getGpuFreq()
        val load = KernelManagerUtils.getGpuBusyPercentage()
        val gov = KernelManagerUtils.getCurrentGpuGovernor()
        val thermal = KernelManagerUtils.getGpuTemperature()
        val resets = KernelManagerUtils.getGpuResetCount()
        val pwrLevel = KernelManagerUtils.getGpuPowerLevelInfo()

        KernelManagerUtils.updateGpuCache(freq)

        postToUi {
            graph.updateValue(freq)
            txtFreq.text = String.format("Current Clock: %.0f MHz", freq / 1_000_000f)
            txtLoad.text = String.format("GPU Load: %d%%", load)
            txtGov.text = "Governor: $gov"
            txtThermal.text = "GPU Thermal: $thermal"
            txtPowerLevel.text = "Power Profile: $pwrLevel"
            txtResets.text = "Hardware Recoveries: $resets"
            if (resets > 0) txtResets.setTextColor(getColor(android.R.color.holo_red_light))
        }

        scheduleNextTick(TICK_MS)
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}
