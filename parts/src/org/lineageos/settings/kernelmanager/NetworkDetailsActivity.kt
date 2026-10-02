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

class NetworkDetailsActivity : MetricDetailActivity() {
    private lateinit var statPeak: TextView
    private lateinit var statDown: TextView
    private lateinit var statUp: TextView

    private val rateTracker = NetRateTracker()
    private var peakKb = 0.0

    override fun onDetailReady() {
        heroLabel.text = "Throughput"
        val down = color(R.color.km_net_alt)
        val up = color(R.color.km_net)
        graph.setGraphColor(down)
        graph.setSecondaryColor(up)
        graph.setUnit("MB/s")
        graph.setAutoScale(1_024L)
        showLegend(down, up)

        statPeak = addStat("Peak")
        statDown = addStat("Downloaded since boot")
        statUp = addStat("Uploaded since boot")

        bgExecutor.execute {
            val rx = KernelManagerUtils.getNetRxCache()
            val tx = KernelManagerUtils.getNetTxCache()
            postToUi {
                graph.setDataPoints(rx)
                graph.setSecondaryDataPoints(tx)
            }
        }
        setFootnote("Per-app network usage is shown in Task Manager.")
    }

    override fun onBackgroundTick() {
        // Cumulative byte counters since boot: the delta gives the rate, the raw value the total.
        val stats = KernelManagerUtils.getNetworkTrafficBytes()
        val (rx, tx) = rateTracker.update(stats[0], stats[1])
        KernelManagerUtils.updateNetCache(rx.toFloat(), tx.toFloat())
        peakKb = maxOf(peakKb, rx + tx)
        val peak = peakKb

        postToUi {
            heroValue.text = formatKbps(rx + tx)
            heroSub.text = "Combined download and upload"
            graph.updateValue(rx.toFloat())
            graph.updateSecondaryValue(tx.toFloat())
            legendA.text = "↓ " + formatKbps(rx)
            legendB.text = "↑ " + formatKbps(tx)
            statPeak.text = formatKbps(peak)
            statDown.text = formatBytes(stats[0])
            statUp.text = formatBytes(stats[1])
        }

        scheduleNextTick(TICK_MS)
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}
