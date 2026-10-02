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

class NetworkDetailsActivity : BaseMetricActivity() {
    private lateinit var graph: LiveGraphView
    private lateinit var txtRx: TextView
    private lateinit var txtTx: TextView
    private lateinit var txtPeak: TextView
    private lateinit var txtTotalDownload: TextView
    private lateinit var txtTotalUpload: TextView

    private val rateTracker = NetRateTracker()
    private var peakKb = 0L

    override val layoutRes = R.layout.activity_network_details

    override fun onViewsReady(root: View) {
        graph = root.findViewById(R.id.net_detail_graph)
        txtRx = root.findViewById(R.id.txt_download_speed)
        txtTx = root.findViewById(R.id.txt_upload_speed)
        txtPeak = root.findViewById(R.id.txt_net_peak)
        txtTotalDownload = root.findViewById(R.id.txt_total_download)
        txtTotalUpload = root.findViewById(R.id.txt_total_upload)

        graph.setMaxScale(10_240L)
        graph.setGraphColor("#FF9100")
        graph.setUnit("MB/s")
        graph.setShowLabel(false)

        bgExecutor.execute {
            val rx = KernelManagerUtils.getNetRxCache()
            val tx = KernelManagerUtils.getNetTxCache()
            val combined = FloatArray(minOf(rx.size, tx.size)) { rx[it] + tx[it] }
            if (combined.isNotEmpty()) postToUi { graph.setDataPoints(combined) }
        }
    }

    override fun onBackgroundTick() {
        // Raw cumulative rx/tx bytes since boot, used both for the rate (via the
        // tracker's delta) and directly for the lifetime totals.
        val stats = KernelManagerUtils.getNetworkTrafficBytes()
        val (rx, tx) = rateTracker.update(stats[0], stats[1])

        val combined = (rx + tx).toLong()
        if (combined > peakKb) peakKb = combined
        val peak = peakKb

        postToUi {
            graph.updateValue(combined)
            txtRx.text = formatKb("↓", rx)
            txtTx.text = formatKb("↑", tx)
            txtPeak.text = "Peak: " + formatKbShort(peak)
            txtTotalDownload.text = "Total downloaded: " + formatBytes(stats[0])
            txtTotalUpload.text = "Total uploaded: " + formatBytes(stats[1])
        }

        scheduleNextTick(TICK_MS)
    }

    private fun formatKb(dir: String, kb: Double) =
        if (kb >= 1024) String.format("%s %.2f MB/s", dir, kb / 1024.0)
        else String.format("%s %.1f KB/s", dir, kb)

    private fun formatKbShort(kb: Long) =
        if (kb >= 1024) String.format("%.1f MB/s", kb / 1024.0) else "$kb KB/s"

    private companion object {
        const val TICK_MS = 1_000L
    }
}
