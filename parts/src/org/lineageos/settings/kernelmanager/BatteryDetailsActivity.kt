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
import kotlin.math.abs

class BatteryDetailsActivity : MetricDetailActivity() {
    private lateinit var statPower: TextView
    private lateinit var statVoltage: TextView
    private lateinit var statTemp: TextView
    private lateinit var statHealth: TextView
    private lateinit var statCapacity: TextView
    private lateinit var statCycles: TextView

    override fun onDetailReady() {
        heroLabel.text = "Battery"
        graph.setGraphColor(color(R.color.km_battery))
        graph.setUnit("mA")
        graph.setAutoScale(1_000L)

        statPower = addStat("Power")
        statVoltage = addStat("Voltage")
        statTemp = addStat("Temperature")
        statHealth = addStat("Health")
        statCapacity = addStat("Capacity")
        statCycles = addStat("Charge cycles")

        bgExecutor.execute {
            val cached = KernelManagerUtils.getBatteryCurrentCache()
            if (cached.isNotEmpty()) postToUi { graph.setDataPoints(cached) }
        }
        setFootnote("The graph shows the current flowing in or out of the battery.")
    }

    override fun onBackgroundTick() {
        val m = KernelManagerUtils.getBatteryMetrics()
        val level = KernelManagerUtils.getBatteryPercentage()
        val current = abs(m.currentMa).toFloat()
        val powerW = current * m.voltageVolts / 1000.0

        KernelManagerUtils.updateBatteryCurrentCache(current)

        postToUi {
            heroValue.text = "$level%"
            heroSub.text = String.format("%s · %.0f mA", m.status, current)
            graph.updateValue(current)

            statPower.text = String.format("%.2f W", powerW)
            statVoltage.text = String.format("%.2f V", m.voltageVolts)
            statTemp.text = String.format("%.1f °C", m.tempC)
            statTemp.setTextColor(
                color(
                    when {
                        m.tempC >= 45 -> R.color.km_bad
                        m.tempC >= 38 -> R.color.km_warn
                        else -> R.color.km_on_surface
                    }
                )
            )
            statHealth.text = "${m.healthPct}% · ${healthLabel(m.healthPct)}"
            statHealth.setTextColor(
                color(
                    when {
                        m.healthPct >= 80 -> R.color.km_good
                        m.healthPct >= 60 -> R.color.km_warn
                        else -> R.color.km_bad
                    }
                )
            )
            statCapacity.text = String.format(
                "%.0f of %.0f mAh", m.realCapacityMah, m.designCapacityMah
            )
            statCycles.text = m.cycleCount.toString()
        }

        scheduleNextTick(TICK_MS)
    }

    private fun healthLabel(pct: Int) = when {
        pct >= 90 -> "Good"
        pct >= 75 -> "Fair"
        pct >= 60 -> "Degraded"
        else -> "Poor"
    }

    private companion object {
        const val TICK_MS = 1_500L
    }
}
