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

import android.widget.LinearLayout
import android.widget.TextView
import org.lineageos.settings.R

class StorageDetailsActivity : MetricDetailActivity() {
    private lateinit var statScheduler: TextView
    private lateinit var statRead: TextView
    private lateinit var statWritten: TextView
    private lateinit var partitionList: LinearLayout

    private var partitionTick = PARTITION_TICK_COUNT
    private val rateTracker = DiskRateTracker()

    override fun onDetailReady() {
        heroLabel.text = "Disk activity"
        val read = color(R.color.km_storage)
        val write = color(R.color.km_storage_alt)
        graph.setGraphColor(read)
        graph.setSecondaryColor(write)
        graph.setUnit("MB/s")
        graph.setAutoScale(10_240L)
        showLegend(read, write)

        statScheduler = addStat("I/O scheduler")
        statRead = addStat("Read since boot")
        statWritten = addStat("Written since boot")

        partitionList = showExtra("Partitions")

        bgExecutor.execute {
            val r = KernelManagerUtils.getStorageReadCache()
            val w = KernelManagerUtils.getStorageWriteCache()
            postToUi {
                graph.setDataPoints(r)
                graph.setSecondaryDataPoints(w)
            }
        }
    }

    override fun onBackgroundTick() {
        // Cumulative sector counters since boot: the delta gives the rate, the raw value the total.
        val sectors = KernelManagerUtils.getRawDiskSectors()
        val (readKbps, writeKbps) = rateTracker.update(sectors)
        val totalRead = if (sectors[0] >= 0) sectors[0] * SECTOR_SIZE_BYTES else 0
        val totalWritten = if (sectors[1] >= 0) sectors[1] * SECTOR_SIZE_BYTES else 0
        val scheduler = KernelManagerUtils.getCurrentIoScheduler()

        var partitions: List<KernelManagerUtils.PartitionInfo>? = null
        if (++partitionTick >= PARTITION_TICK_COUNT) {
            partitions = KernelManagerUtils.getPartitionInfo()
            partitionTick = 0
        }

        KernelManagerUtils.updateStorageCache(readKbps.toFloat(), writeKbps.toFloat())

        postToUi {
            heroValue.text = formatKbps((readKbps + writeKbps).toDouble())
            heroSub.text = "Combined read and write"
            graph.updateValue(readKbps)
            graph.updateSecondaryValue(writeKbps.toFloat())
            legendA.text = "Read " + formatKbps(readKbps.toDouble())
            legendB.text = "Write " + formatKbps(writeKbps.toDouble())
            statScheduler.text = scheduler.uppercase()
            statRead.text = formatBytes(totalRead)
            statWritten.text = formatBytes(totalWritten)
            partitions?.let(::renderPartitions)
        }

        scheduleNextTick(TICK_MS)
    }

    private fun renderPartitions(partitions: List<KernelManagerUtils.PartitionInfo>) {
        partitionList.removeAllViews()
        for (p in partitions) {
            val tint = color(
                when {
                    p.usedPercent >= 90 -> R.color.km_bad
                    p.usedPercent >= 75 -> R.color.km_warn
                    else -> R.color.km_storage
                }
            )
            addBarRow(
                partitionList,
                "${p.label}  ·  ${p.mountPath}",
                "${p.usedPercent}%",
                tint,
                p.usedPercent,
                "${formatMb(p.usedMb)} of ${formatMb(p.totalMb)} used"
            )
        }
    }

    private fun formatMb(mb: Long) =
        if (mb >= 1024) String.format("%.1f GB", mb / 1024.0) else "$mb MB"

    private companion object {
        const val TICK_MS = 1_000L
        const val PARTITION_TICK_COUNT = 10
        const val SECTOR_SIZE_BYTES = 512L
    }
}
