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

import kotlin.math.max

/**
 * The raw kernel counters only ever grow, so every screen keeps its own tracker
 * to turn them into a rate. Sharing one would let screens reset each other's
 * previous sample.
 */
class NetRateTracker {
    private var lastRx = 0L
    private var lastTx = 0L
    private var lastTime = 0L

    /** Returns the {rx, tx} rate in KB/s, {0, 0} for the first sample. */
    fun update(rxBytes: Long, txBytes: Long, now: Long = System.currentTimeMillis()): DoubleArray {
        val rates = if (lastTime > 0 && now > lastTime) {
            val secs = (now - lastTime) / 1000.0
            doubleArrayOf(
                max(rxBytes - lastRx, 0) / secs / 1024.0,
                max(txBytes - lastTx, 0) / secs / 1024.0
            )
        } else {
            doubleArrayOf(0.0, 0.0)
        }
        lastRx = rxBytes
        lastTx = txBytes
        lastTime = now
        return rates
    }

    /** True once a second sample was taken, so the rates mean something. */
    val isPrimed get() = lastTime > 0
}

class DiskRateTracker {
    private var lastRead = -1L
    private var lastWrite = -1L
    private var lastTime = -1L

    /** Returns the {read, write} rate in KB/s from raw sector counters (512 byte sectors). */
    fun update(sectors: LongArray, now: Long = System.currentTimeMillis()): LongArray {
        if (sectors[0] < 0) return longArrayOf(0, 0)

        val rates = if (lastTime > 0 && now > lastTime) {
            val secs = (now - lastTime) / 1000.0
            longArrayOf(
                (max(sectors[0] - lastRead, 0) / 2.0 / secs).toLong(),
                (max(sectors[1] - lastWrite, 0) / 2.0 / secs).toLong()
            )
        } else {
            longArrayOf(0, 0)
        }
        lastRead = sectors[0]
        lastWrite = sectors[1]
        lastTime = now
        return rates
    }
}

/** Formats a byte count with whichever of B/KB/MB/GB/TB keeps the number readable. */
fun formatBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    val tb = gb / 1024.0

    return when {
        tb >= 1.0 -> String.format("%.2f TB", tb)
        gb >= 1.0 -> String.format("%.2f GB", gb)
        mb >= 1.0 -> String.format("%.1f MB", mb)
        kb >= 1.0 -> String.format("%.0f KB", kb)
        else -> "$bytes B"
    }
}

/** Formats a KB/s rate as KB/s or MB/s. */
fun formatKbps(kbps: Double): String =
    if (kbps >= 1024) String.format("%.1f MB/s", kbps / 1024.0) else String.format("%.0f KB/s", kbps)
