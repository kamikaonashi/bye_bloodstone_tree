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
import android.widget.ProgressBar
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView
import kotlin.math.abs
import kotlin.math.min

class BatteryDetailsActivity : BaseMetricActivity() {
    private lateinit var currentGraph: LiveGraphView
    private lateinit var txtHealth: TextView
    private lateinit var txtCycles: TextView
    private lateinit var txtCurrent: TextView
    private lateinit var txtVoltage: TextView
    private lateinit var txtCapacity: TextView
    private lateinit var txtTotalPower: TextView
    private lateinit var txtThermal: TextView
    private lateinit var appListContainer: LinearLayout

    override val layoutRes = R.layout.activity_battery_details

    override fun onViewsReady(root: View) {
        currentGraph = root.findViewById(R.id.battery_current_graph)
        txtHealth = root.findViewById(R.id.txt_battery_health)
        txtCycles = root.findViewById(R.id.txt_battery_cycles)
        txtCurrent = root.findViewById(R.id.txt_battery_current)
        txtVoltage = root.findViewById(R.id.txt_battery_voltage)
        txtCapacity = root.findViewById(R.id.txt_battery_capacity)
        txtTotalPower = root.findViewById(R.id.txt_battery_total_power)
        txtThermal = root.findViewById(R.id.txt_battery_thermal)
        appListContainer = root.findViewById(R.id.battery_app_list_container)

        currentGraph.setMaxScale(3_000L)
        currentGraph.setGraphColor("#FFEB3B")
        currentGraph.setUnit("mA")
        // "Current: X mA" below already shows this value
        currentGraph.setShowLabel(false)

        bgExecutor.execute {
            val cached = KernelManagerUtils.getBatteryCurrentCache()
            if (cached.isNotEmpty()) postToUi { currentGraph.setDataPoints(cached) }
        }
    }

    override fun onBackgroundTick() {
        val metrics = KernelManagerUtils.getBatteryMetrics()
        val apps = KernelManagerUtils.getAppResourceProfiles(this)

        val absoluteCurrent = abs(metrics.currentMa).toFloat()
        val totalPowerMw = absoluteCurrent * metrics.voltageVolts

        KernelManagerUtils.updateBatteryCurrentCache(absoluteCurrent)

        postToUi {
            currentGraph.updateValue(absoluteCurrent)

            txtHealth.text = String.format(
                "Battery Health: %d%%  (%s)", metrics.healthPct, healthLabel(metrics.healthPct)
            )
            txtHealth.setTextColor(healthColor(metrics.healthPct))
            txtCycles.text = String.format("Charge cycles: %d", metrics.cycleCount)

            // Use the kernel-reported status directly rather than inferring the direction
            // from the sign of current_now, that sign convention is not standardized
            // across vendor power_supply drivers.
            val isDischarging = "Discharging".equals(metrics.status, ignoreCase = true)
            txtCurrent.text = String.format("Current: %.1f mA  (%s)", absoluteCurrent, metrics.status)
            txtCurrent.setTextColor(if (isDischarging) 0xFFFF5252.toInt() else 0xFF00E676.toInt())

            txtVoltage.text = String.format("Voltage: %.3f V", metrics.voltageVolts)
            txtCapacity.text = String.format(
                "Capacity: %.0f / %.0f mAh", metrics.realCapacityMah, metrics.designCapacityMah
            )

            txtTotalPower.text = String.format(
                "Instantaneous draw: %.0f mW  (%.2f W)", totalPowerMw, totalPowerMw / 1000.0
            )
            txtTotalPower.setTextColor(powerColor(totalPowerMw))

            txtThermal.text = String.format("Battery temp: %.1f°C", metrics.tempC)
            txtThermal.setTextColor(tempColor(metrics.tempC))

            renderAppDrainProfiles(apps, totalPowerMw)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderAppDrainProfiles(
        apps: List<KernelManagerUtils.AppResourceProfile>,
        totalPowerMw: Double
    ) {
        appListContainer.removeAllViews()

        for (app in apps) {
            val row = LayoutInflater.from(this)
                .inflate(R.layout.item_battery_app_row, appListContainer, false)
            val color = drainColor(app.drainCategory)

            row.findViewById<TextView>(R.id.batt_app_name).text = app.processName.substringAfterLast('.')
            row.findViewById<TextView>(R.id.batt_app_drain).apply {
                text = String.format("%.0f mW  (%.0f MB)", app.estimatedDrainMw, app.ramUsedMb)
                setTextColor(color)
            }
            row.findViewById<TextView>(R.id.batt_app_category).apply {
                text = app.drainCategory
                setTextColor(color)
            }
            if (totalPowerMw > 0) {
                row.findViewById<ProgressBar>(R.id.batt_app_bar).apply {
                    max = 100
                    progress = min(100.0, app.estimatedDrainMw / totalPowerMw * 100.0).toInt()
                    progressDrawable.setTint(color)
                }
            }

            appListContainer.addView(row)
        }
    }

    private fun healthLabel(pct: Int) = when {
        pct >= 90 -> "Good"
        pct >= 75 -> "Fair"
        pct >= 60 -> "Degraded"
        else -> "Poor"
    }

    private fun healthColor(pct: Int) = when {
        pct >= 90 -> 0xFF00E676.toInt()
        pct >= 75 -> 0xFF69F0AE.toInt()
        pct >= 60 -> 0xFFFF9100.toInt()
        else -> 0xFFFF5252.toInt()
    }

    private fun powerColor(mw: Double) = when {
        mw < 500 -> 0xFF00E676.toInt()
        mw < 2000 -> 0xFFFF9100.toInt()
        else -> 0xFFFF5252.toInt()
    }

    private fun tempColor(c: Float) = when {
        c < 35 -> 0xFF69F0AE.toInt()
        c < 45 -> 0xFFFF9100.toInt()
        else -> 0xFFFF5252.toInt()
    }

    private fun drainColor(category: String) = when (category) {
        "Heavy" -> 0xFFFF5252.toInt()
        "Moderate" -> 0xFFFF9100.toInt()
        "Light" -> 0xFFFFEB3B.toInt()
        else -> 0xFF69F0AE.toInt()
    }

    private companion object {
        const val TICK_MS = 1_500L
    }
}
