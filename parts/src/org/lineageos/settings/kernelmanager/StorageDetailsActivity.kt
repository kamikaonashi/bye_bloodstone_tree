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

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

class StorageDetailsActivity : BaseMetricActivity() {
    private lateinit var readGraph: LiveGraphView
    private lateinit var writeGraph: LiveGraphView
    private lateinit var txtReadSpeed: TextView
    private lateinit var txtWriteSpeed: TextView
    private lateinit var txtScheduler: TextView
    private lateinit var txtTotalRead: TextView
    private lateinit var txtTotalWritten: TextView
    private lateinit var partitionContainer: LinearLayout

    private var partitionTick = PARTITION_TICK_COUNT
    private val rateTracker = DiskRateTracker()

    override val layoutRes = R.layout.activity_storage_details

    override fun onViewsReady(root: View) {
        readGraph = root.findViewById(R.id.storage_read_graph)
        writeGraph = root.findViewById(R.id.storage_write_graph)
        txtReadSpeed = root.findViewById(R.id.txt_read_speed)
        txtWriteSpeed = root.findViewById(R.id.txt_write_speed)
        txtScheduler = root.findViewById(R.id.txt_io_scheduler_current)
        txtTotalRead = root.findViewById(R.id.txt_total_read)
        txtTotalWritten = root.findViewById(R.id.txt_total_written)
        partitionContainer = root.findViewById(R.id.partition_list_container)

        readGraph.apply {
            setMaxScale(GRAPH_MAX_KBPS)
            setGraphColor("#00E676")
            setUnit("MB/s")
            setShowLabel(false)
        }
        writeGraph.apply {
            setMaxScale(GRAPH_MAX_KBPS)
            setGraphColor("#FF9100")
            setUnit("MB/s")
            setShowLabel(false)
        }

        bgExecutor.execute {
            val read = KernelManagerUtils.getStorageReadCache()
            val write = KernelManagerUtils.getStorageWriteCache()
            postToUi {
                if (read.isNotEmpty()) readGraph.setDataPoints(read)
                if (write.isNotEmpty()) writeGraph.setDataPoints(write)
            }
        }
    }

    override fun onBackgroundTick() {
        // Raw cumulative counters since boot, used both for the rate (via the
        // tracker's delta) and directly for the lifetime totals.
        val sectors = KernelManagerUtils.getRawDiskSectors()
        val (readKbps, writeKbps) = rateTracker.update(sectors)

        // Total bytes since boot = sectors x 512
        val totalReadBytes = if (sectors[0] >= 0) sectors[0] * SECTOR_SIZE_BYTES else 0
        val totalWrittenBytes = if (sectors[1] >= 0) sectors[1] * SECTOR_SIZE_BYTES else 0

        val scheduler = KernelManagerUtils.getCurrentIoScheduler()

        partitionTick++
        var partitions: List<KernelManagerUtils.PartitionInfo>? = null
        if (partitionTick >= PARTITION_TICK_COUNT) {
            partitions = KernelManagerUtils.getPartitionInfo()
            partitionTick = 0
        }

        KernelManagerUtils.updateStorageCache(readKbps.toFloat(), writeKbps.toFloat())

        postToUi {
            readGraph.updateValue(readKbps)
            writeGraph.updateValue(writeKbps)

            txtReadSpeed.text = formatSpeed("Read", readKbps)
            txtWriteSpeed.text = formatSpeed("Write", writeKbps)
            txtScheduler.text = "I/O Scheduler: " + scheduler.uppercase()

            txtTotalRead.text = "Total read: " + formatBytes(totalReadBytes)
            txtTotalWritten.text = "Total written: " + formatBytes(totalWrittenBytes)

            partitions?.let(::renderPartitions)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderPartitions(partitions: List<KernelManagerUtils.PartitionInfo>) {
        partitionContainer.removeAllViews()

        for (p in partitions) {
            val row = LayoutInflater.from(this)
                .inflate(R.layout.item_partition_row, partitionContainer, false)

            row.findViewById<TextView>(R.id.partition_label).text =
                String.format("%s  (%s)", p.label, p.mountPath)

            row.findViewById<TextView>(R.id.partition_usage_text).apply {
                text = String.format(
                    "%s / %s  (%d%%)", formatMb(p.usedMb), formatMb(p.totalMb), p.usedPercent
                )
                setTextColor(
                    getColor(
                        when {
                            p.usedPercent >= 90 -> android.R.color.holo_red_light
                            p.usedPercent >= 75 -> android.R.color.holo_orange_light
                            else -> android.R.color.darker_gray
                        }
                    )
                )
            }

            row.findViewById<ProgressBar>(R.id.partition_progress).apply {
                max = 100
                progress = p.usedPercent
                progressDrawable.setTint(
                    Color.parseColor(
                        when {
                            p.usedPercent >= 90 -> "#FF5252"
                            p.usedPercent >= 75 -> "#FF9100"
                            else -> "#00E676"
                        }
                    )
                )
            }

            partitionContainer.addView(row)
        }
    }

    private fun formatSpeed(prefix: String, kbps: Long) =
        if (kbps >= 1024) String.format("%s: %.1f MB/s", prefix, kbps / 1024.0)
        else String.format("%s: %d KB/s", prefix, kbps)

    private fun formatMb(mb: Long) =
        if (mb >= 1024) String.format("%.1f GB", mb / 1024.0) else "$mb MB"

    private companion object {
        const val TICK_MS = 1_000L
        const val PARTITION_TICK_COUNT = 10
        const val GRAPH_MAX_KBPS = 500_000L
        const val SECTOR_SIZE_BYTES = 512L
    }
}
