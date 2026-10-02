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

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.TrafficStats
import android.os.Build
import android.os.Debug
import android.os.StatFs
import android.os.SystemProperties
import android.util.Log
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object KernelManagerUtils {
    private const val TAG = "KernelManagerUtils"

    private const val CPUFREQ_PATH = "/sys/devices/system/cpu/cpufreq"
    private const val GPU_PATH = "/sys/class/kgsl/kgsl-3d0"
    private const val GPU_DEVFREQ_PATH = "$GPU_PATH/devfreq"
    private const val BATTERY_PATH = "/sys/class/power_supply/battery/"
    private const val THERMAL_PATH = "/sys/class/thermal"

    private const val TCP_PROP = "persist.vendor.darkmoon.tcp_congestion"

    private val STORAGE_BLOCKS = listOf("sda", "sdb", "sdc", "sdd", "sde", "sdf")

    private val PARTITION_MOUNT_LABELS = listOf(
        "/data" to "Data",
        "/system" to "System",
        "/vendor" to "Vendor"
    )

    private const val DEFAULT_CPU_MAX_FREQ = 2_000_000L
    private const val DEFAULT_GPU_MAX_FREQ = 840_000_000L
    private const val OWN_PACKAGE = "org.lineageos.settings"

    // ── Data classes ──────────────────────────────────────────────────────────

    class AppCpuInfo(val processName: String, val cpuPercentage: Float, val pid: Int)

    class AppMemoryInfo(val packageName: String, val memoryMb: Double, val pid: Int)

    class ProcessEntry(
        val processName: String,
        val packageName: String,
        val pid: Int,
        val uid: Int,
        val pkgList: Array<String>?,
        val cpuPercent: Float
    ) {
        var ramMb = 0.0
        var rxKb = 0.0
        var txKb = 0.0
        var isFrozen = false
    }

    class PartitionInfo(
        val label: String,
        val mountPath: String,
        val totalMb: Long,
        val usedMb: Long,
        val freeMb: Long,
        val usedPercent: Int
    )

    class BatteryMetrics(
        val healthPct: Int,
        val cycleCount: Int,
        val currentMa: Double,
        val voltageVolts: Double,
        val realCapacityMah: Double,
        val designCapacityMah: Double,
        val status: String,
        val tempC: Float
    )

    class AppResourceProfile(
        val processName: String,
        val packageName: String,
        val ramUsedMb: Double,
        val estimatedDrainMw: Double,
        val drainCategory: String
    )

    class WakeupSourceInfo(
        val name: String,
        val totalTimeMs: Long,
        val activeCount: Long,
        val wakeupCount: Long,
        val maxTimeMs: Long
    )

    // ── Performance profiles ──────────────────────────────────────────────────

    /**
     * Governor presets of the profile row. For each node the first available
     * governor of the list wins, so the darkmoon governors the device boots
     * with are preferred and the stock ones are only a fallback.
     */
    enum class Profile(
        val key: String,
        val cpuGovernors: List<String>,
        val gpuGovernors: List<String>
    ) {
        BATTERY("battery", listOf("powersave"), listOf("powersave")),
        BALANCED(
            "balanced",
            listOf("darkmoon", "schedutil"),
            listOf("darkmoon-gpu", "msm-adreno-tz")
        ),
        PERFORMANCE("performance", listOf("performance"), listOf("performance"));

        companion object {
            fun forCpuGovernor(governor: String): Profile? =
                entries.firstOrNull { governor in it.cpuGovernors }
        }
    }

    /** Applies a profile, returns the CPU and GPU governor that were set (null if none). */
    fun applyProfile(profile: Profile): Pair<String?, String?> {
        val cpu = profile.cpuGovernors.firstOrNull {
            it in getAvailableCpuGovernors() && setCpuGovernor(it)
        }
        val gpu = profile.gpuGovernors.firstOrNull {
            it in getAvailableGpuGovernors() && setGpuGovernor(it)
        }
        return cpu to gpu
    }

    // ── Ring-buffer caches ────────────────────────────────────────────────────

    private const val CACHE_SIZE = 60

    private class Ring {
        private val data = FloatArray(CACHE_SIZE)
        private var head = 0
        private var count = 0

        @Synchronized
        fun add(value: Float) {
            if (count < CACHE_SIZE) {
                data[count++] = value
            } else {
                data[head] = value
                head = (head + 1) % CACHE_SIZE
            }
        }

        @Synchronized
        fun toArray() = FloatArray(count) { data[(head + it) % CACHE_SIZE] }
    }

    private val cpuCaches = HashMap<Int, Ring>()
    private val gpuCache = Ring()
    private val ramCache = Ring()
    private val netRxCache = Ring()
    private val netTxCache = Ring()
    private val storageReadCache = Ring()
    private val storageWriteCache = Ring()
    private val batteryCurrentCache = Ring()

    fun updateCpuCache(core: Int, freq: Long) =
        synchronized(cpuCaches) { cpuCaches.getOrPut(core) { Ring() } }.add(freq.toFloat())

    fun getCpuCache(core: Int): FloatArray =
        synchronized(cpuCaches) { cpuCaches[core] }?.toArray() ?: FloatArray(0)

    fun updateGpuCache(freq: Long) = gpuCache.add(freq.toFloat())
    fun getGpuCache() = gpuCache.toArray()

    fun updateRamCache(usedKb: Float) = ramCache.add(usedKb)
    fun getRamCache() = ramCache.toArray()

    fun updateNetCache(rx: Float, tx: Float) {
        netRxCache.add(rx)
        netTxCache.add(tx)
    }

    fun getNetRxCache() = netRxCache.toArray()
    fun getNetTxCache() = netTxCache.toArray()

    fun updateStorageCache(read: Float, write: Float) {
        storageReadCache.add(read)
        storageWriteCache.add(write)
    }

    fun getStorageReadCache() = storageReadCache.toArray()
    fun getStorageWriteCache() = storageWriteCache.toArray()

    fun updateBatteryCurrentCache(mA: Float) = batteryCurrentCache.add(mA)
    fun getBatteryCurrentCache() = batteryCurrentCache.toArray()

    // ── Process / CPU tracking ────────────────────────────────────────────────

    private val pidJiffies = HashMap<Int, Long>()
    private var lastTotalJiffies = 0L
    private var cpuSnapshotReady = false
    private var cpuCount = -1

    private val uidNetCache = HashMap<Int, LongArray>()

    private var lastCpuTime = 0L
    private var lastIdleTime = 0L

    // ── Governor / tunables ───────────────────────────────────────────────────

    private fun readList(path: String, fallback: List<String>): List<String> =
        readNode(path).split(Regex("\\s+")).filter { it.isNotEmpty() }.ifEmpty { fallback }

    private fun cpuPolicies(): List<File> =
        File(CPUFREQ_PATH).listFiles { f -> f.name.startsWith("policy") }?.toList().orEmpty()

    fun getAvailableCpuGovernors() = readList(
        "$CPUFREQ_PATH/policy0/scaling_available_governors",
        listOf("schedutil", "performance", "powersave")
    )

    fun getCurrentCpuGovernor() =
        readNode("$CPUFREQ_PATH/policy0/scaling_governor").ifEmpty { "schedutil" }

    fun setCpuGovernor(governor: String): Boolean =
        cpuPolicies().map { writeNode("${it.path}/scaling_governor", governor) }.any { it }

    fun getAvailableGpuGovernors() = readList(
        "$GPU_DEVFREQ_PATH/available_governors",
        listOf("msm-adreno-tz", "performance", "powersave")
    )

    fun getCurrentGpuGovernor() =
        readNode("$GPU_DEVFREQ_PATH/governor").ifEmpty { "msm-adreno-tz" }

    fun setGpuGovernor(governor: String) = writeNode("$GPU_DEVFREQ_PATH/governor", governor)

    // ── CPU metrics ───────────────────────────────────────────────────────────

    fun getCpuFreq(core: Int) =
        parseLongSafe(readNode("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq"))

    fun getCpuMaxFreq(core: Int): Long {
        val value = parseLongSafe(
            readNode("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_max_freq")
        )
        return if (value > 0) value else DEFAULT_CPU_MAX_FREQ
    }

    fun getCpuCount(): Int {
        if (cpuCount > 0) return cpuCount
        var count = 0
        while (File("/sys/devices/system/cpu/cpu$count").exists()) count++
        cpuCount = if (count > 0) count else 8
        return cpuCount
    }

    fun getSoCName(): String =
        (Build.SOC_MODEL.takeIf { it.isNotEmpty() } ?: Build.HARDWARE).uppercase()

    fun getCpuCacheInfo(): String {
        val l3 = readNode("/sys/devices/system/cpu/cpu0/cache/index3/size")
        if (l3.isNotEmpty()) return "L3: $l3"
        val l2 = readNode("/sys/devices/system/cpu/cpu0/cache/index2/size")
        return if (l2.isNotEmpty()) "L2: $l2" else "Cache: Shared L2/L3"
    }

    fun getCpuTemperature(): String {
        val t0 = readThermalZoneC("cpuss-0-usr")
        val t1 = readThermalZoneC("cpuss-1-usr")
        if (t0 > 0 && t1 > 0) return String.format("%.0f°C / %.0f°C", t0, t1)
        if (t0 > 0) return String.format("%.0f°C", t0)
        if (t1 > 0) return String.format("%.0f°C", t1)

        val silver = (0..5).maxOf { readThermalZoneC("cpu-0-$it-usr") }
        val gold = (0..3).maxOf { readThermalZoneC("cpu-1-$it-usr") }
        if (silver > 0 || gold > 0) return String.format("%.0f°C / %.0f°C", silver, gold)
        return "N/A"
    }

    // ── GPU metrics ───────────────────────────────────────────────────────────

    fun getGpuFreq() = parseLongSafe(readNode("$GPU_PATH/gpuclk"))

    fun getGpuMaxFreq(): Long {
        val value = parseLongSafe(readNode("$GPU_PATH/max_gpuclk"))
        return if (value > 0) value else DEFAULT_GPU_MAX_FREQ
    }

    fun getGpuModel() = readNode("$GPU_PATH/gpu_model").ifEmpty { "Adreno (Unknown)" }

    fun getGpuBusyPercentage() =
        readNode("$GPU_PATH/gpu_busy_percentage").filter { it.isDigit() }.toIntOrNull() ?: 0

    fun getGpuResetCount() = parseLongSafe(readNode("$GPU_PATH/reset_count")).toInt()

    fun getGpuPowerLevelInfo(): String {
        val cur = readNode("$GPU_PATH/default_pwrlevel")
        val max = readNode("$GPU_PATH/num_pwrlevels")
        if (cur.isEmpty() || max.isEmpty()) return "Dynamic Scaling"
        return "Level $cur [Max steps: $max]"
    }

    fun getGpuFreqTable(): String {
        val value = readNode("$GPU_PATH/freq_table_mhz")
        if (value.isEmpty()) return "Dynamic scaling"
        return value.trim().split(Regex("\\s+")).joinToString("  |  ") { "$it MHz" }
    }

    fun getGpuTemperature(): String {
        val temps = listOf("gpuss-0-usr", "gpuss-1-usr").map { readThermalZoneC(it) }.filter { it > 0 }
        if (temps.isEmpty()) return getCpuTemperature()
        // A positive gpuss-max-step reading means the GPU is being thermally stepped down
        val throttled = parseLongSafe(readNode(thermalZonePath("gpuss-max-step") + "/temp")) > 0
        return String.format("%.0f°C%s", temps.average(), if (throttled) " ⚠" else "")
    }

    // ── Network ───────────────────────────────────────────────────────────────

    /**
     * Returns cumulative {rxBytes, txBytes} for wlan0/rmnet_data since boot. These
     * are raw kernel counters that only reset on reboot, so callers computing a
     * live rate track their own previous sample and take the delta.
     */
    fun getNetworkTrafficBytes(): LongArray {
        var rxTotal = 0L
        var txTotal = 0L
        for (line in readNodeLines("/proc/net/dev")) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("wlan0") && !trimmed.startsWith("rmnet_data")) continue
            val tokens = trimmed.split(Regex("\\s+"))
            if (tokens.size > 9) {
                rxTotal += parseLongSafe(tokens[1])
                txTotal += parseLongSafe(tokens[9])
            }
        }
        return longArrayOf(rxTotal, txTotal)
    }

    // ── RAM / memory ──────────────────────────────────────────────────────────

    /** Returns {total, used, available} in kB. */
    fun getMemInfo(): LongArray {
        var total = 0L
        var available = 0L
        for (line in readNodeLines("/proc/meminfo")) {
            if (line.startsWith("MemTotal:")) {
                total = parseMemKb(line)
            } else if (line.startsWith("MemAvailable:")) {
                available = parseMemKb(line)
            }
            if (total > 0 && available > 0) break
        }
        return longArrayOf(total, total - available, available)
    }

    fun getZramMetrics(): String {
        fun mb(node: String) = parseLongSafe(readNode("/sys/block/zram0/$node")) / 1024 / 1024
        val diskMb = mb("disksize")
        val memMb = mb("mem_used_total")
        val origMb = mb("orig_data_size")
        val compMb = mb("compr_data_size")
        val sb = StringBuilder("Swap pool: $diskMb MB  |  In-use: $memMb MB")
        if (origMb > 0 && compMb > 0 && compMb < origMb) {
            sb.append(
                String.format(
                    "\nCompression: %.1f:1  (%d → %d MB)",
                    origMb.toFloat() / compMb, origMb, compMb
                )
            )
        }
        return sb.toString()
    }

    /** PSS in MB for the given processes, null entries for those that could not be read. */
    private fun pssMb(am: ActivityManager, pids: IntArray): List<Double?>? = try {
        am.getProcessMemoryInfo(pids)?.map { it?.let { info -> info.totalPss / 1024.0 } }
    } catch (e: Exception) {
        null
    }

    private fun runningProcesses(ctx: Context) =
        ctx.getSystemService(ActivityManager::class.java)?.runningAppProcesses

    fun getRunningAppsByMemory(ctx: Context): List<AppMemoryInfo> {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val processes = am.runningAppProcesses?.take(30).orEmpty()
        if (processes.isEmpty()) return emptyList()
        val pss = pssMb(am, IntArray(processes.size) { processes[it].pid }) ?: return emptyList()

        return processes.indices
            .filter { it < pss.size && pss[it] != null }
            .filter { !processes[it].processName.contains(OWN_PACKAGE) }
            .filter { pss[it]!! > 0.1 }
            .map { AppMemoryInfo(processes[it].processName, pss[it]!!, processes[it].pid) }
            .sortedByDescending { it.memoryMb }
    }

    // ── Storage ───────────────────────────────────────────────────────────────

    /**
     * Returns raw cumulative sector counters for the primary storage device (sda):
     * {sectorsRead, sectorsWritten}, or {-1, -1} if unreadable. Stateless by
     * design, each caller tracks its own previous sample. Also usable as
     * "since boot" totals (multiply by 512 for bytes).
     */
    fun getRawDiskSectors(): LongArray {
        for (line in readNodeLines("/proc/diskstats")) {
            val tokens = line.trim().split(Regex("\\s+"))
            if (tokens.size > 10 && tokens[2] == "sda") {
                return longArrayOf(parseLongSafe(tokens[5]), parseLongSafe(tokens[9]))
            }
        }
        return longArrayOf(-1, -1)
    }

    fun getPartitionInfo(): List<PartitionInfo> = PARTITION_MOUNT_LABELS.mapNotNull { (path, label) ->
        try {
            val sf = StatFs(path)
            val blockSize = sf.blockSizeLong
            val totalBytes = sf.blockCountLong * blockSize
            val freeBytes = sf.availableBlocksLong * blockSize
            val usedBytes = totalBytes - freeBytes
            PartitionInfo(
                label, path,
                totalBytes / 1024 / 1024, usedBytes / 1024 / 1024, freeBytes / 1024 / 1024,
                if (totalBytes > 0) (usedBytes * 100 / totalBytes).toInt() else 0
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun schedulerNodes() = STORAGE_BLOCKS
        .map { "/sys/block/$it/queue/scheduler" }
        .filter { File(it).exists() }

    fun getAvailableIoSchedulers(): List<String> {
        for (path in schedulerNodes()) {
            val raw = readNode(path)
            if (raw.isEmpty()) continue
            return raw.split(Regex("\\s+"))
                .map { it.removeSurrounding("[", "]") }
                .filter { it.isNotEmpty() }
                .distinct()
        }
        return listOf("none")
    }

    fun getCurrentIoScheduler(): String {
        for (path in schedulerNodes()) {
            readNode(path).split(Regex("\\s+")).firstOrNull { it.startsWith("[") }
                ?.let { return it.removeSurrounding("[", "]") }
        }
        return "none"
    }

    fun setIoScheduler(scheduler: String): Boolean =
        schedulerNodes().map { writeNode(it, scheduler) }.any { it }

    // ── TCP ───────────────────────────────────────────────────────────────────

    fun getAvailableTcpCongestion() = readList(
        "/proc/sys/net/ipv4/tcp_available_congestion_control", listOf("cubic", "reno")
    )

    fun getCurrentTcpCongestion() =
        readNode("/proc/sys/net/ipv4/tcp_congestion_control").ifEmpty { "cubic" }

    /** Persisted through a property, init applies it to the sysctl at boot and on change. */
    fun setTcpCongestion(algorithm: String): Boolean = try {
        SystemProperties.set(TCP_PROP, algorithm)
        true
    } catch (e: Exception) {
        Log.e(TAG, "Failed setting TCP congestion property", e)
        false
    }

    // ── Battery ───────────────────────────────────────────────────────────────

    fun getBatteryMetrics(): BatteryMetrics {
        fun node(name: String) = parseLongSafe(readNode(BATTERY_PATH + name))

        var chargeFull = node("charge_full") / 1000.0
        var chargeDesign = node("charge_full_design") / 1000.0
        if (chargeFull <= 0) chargeFull = node("saved_cc") / 1000.0
        if (chargeDesign <= 0) chargeDesign = 5000.0

        val status = readNode(BATTERY_PATH + "status")
        return BatteryMetrics(
            healthPct = if (chargeFull > 0 && chargeDesign > 0) {
                min(100, (chargeFull / chargeDesign * 100.0).roundToInt())
            } else {
                100
            },
            cycleCount = node("cycle_count").toInt(),
            currentMa = node("current_now") / 1000.0,
            voltageVolts = node("voltage_now") / 1_000_000.0,
            realCapacityMah = chargeFull,
            designCapacityMah = chargeDesign,
            status = status.ifEmpty { "Unknown" },
            tempC = node("temp") / 10.0f
        )
    }

    fun getBatteryPercentage() = parseLongSafe(readNode(BATTERY_PATH + "capacity")).toInt()

    // ── Wakeup sources ────────────────────────────────────────────────────────

    /**
     * Reads every entry under /sys/class/wakeup/, which needs no debugfs. Sources
     * that never activated are filtered out, and the rest are sorted by total
     * time descending: the source that held the device awake longest is almost
     * always the one worth investigating for battery drain.
     */
    fun getWakeupSources(): List<WakeupSourceInfo> {
        val entries = File("/sys/class/wakeup").listFiles() ?: return emptyList()
        return entries.mapNotNull { entry ->
            val name = readNode(entry.path + "/name")
            val totalTimeMs = parseLongSafe(readNode(entry.path + "/total_time_ms"))
            if (name.isEmpty() || totalTimeMs <= 0) return@mapNotNull null
            WakeupSourceInfo(
                name, totalTimeMs,
                parseLongSafe(readNode(entry.path + "/active_count")),
                parseLongSafe(readNode(entry.path + "/wakeup_count")),
                parseLongSafe(readNode(entry.path + "/max_time_ms"))
            )
        }.sortedByDescending { it.totalTimeMs }
    }

    /** Device uptime in milliseconds, from /proc/uptime. */
    fun getUptimeMs(): Long {
        val seconds = readNode("/proc/uptime").trim().split(Regex("\\s+")).firstOrNull()
            ?.toDoubleOrNull() ?: return 0
        return (seconds * 1000).toLong()
    }

    fun getAppResourceProfiles(ctx: Context): List<AppResourceProfile> {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return emptyList()
        val procs = am.runningAppProcesses?.take(30).orEmpty()
        val pss = pssMb(am, IntArray(procs.size) { procs[it].pid }) ?: return emptyList()

        val batt = getBatteryMetrics()
        val totalDevicePowerMw = abs(batt.currentMa) * batt.voltageVolts
        val usePmicSplit = totalDevicePowerMw > 50 && totalDevicePowerMw < 15_000 &&
            "Discharging".equals(batt.status, ignoreCase = true)

        val ramPerApp = procs.indices.map { i ->
            if (i >= pss.size || procs[i].processName.contains(OWN_PACKAGE)) null else pss[i]
        }
        val totalAppRamMb = ramPerApp.sumOf { it ?: 0.0 }

        return procs.indices.mapNotNull { i ->
            val ram = ramPerApp[i] ?: return@mapNotNull null
            if (ram < 10.0) return@mapNotNull null
            val processName = procs[i].processName
            val drain = if (usePmicSplit && totalAppRamMb > 0) {
                ram / totalAppRamMb * totalDevicePowerMw
            } else {
                ram * 0.15
            }
            AppResourceProfile(
                processName, processName.substringBefore(':'), ram, drain, drainCategory(drain)
            )
        }.sortedByDescending { it.estimatedDrainMw }
    }

    private fun drainCategory(mw: Double) = when {
        mw < 30 -> "Idle"
        mw < 120 -> "Light"
        mw < 400 -> "Moderate"
        else -> "Heavy"
    }

    // ── Process manager ───────────────────────────────────────────────────────

    @Synchronized
    fun getRunningAppsByCpu(): List<AppCpuInfo> {
        val result = ArrayList<AppCpuInfo>()
        val totalNow = readTotalJiffies()
        val totalDelta = totalNow - lastTotalJiffies
        lastTotalJiffies = totalNow

        val entries = File("/proc").listFiles() ?: return result
        val newSnapshot = HashMap<Int, Long>()
        for (entry in entries) {
            val pid = entry.name.toIntOrNull() ?: continue

            val statLine = readNode("/proc/$pid/stat")
            val commEnd = statLine.lastIndexOf(')')
            if (commEnd < 0) continue
            val comm = statLine.substring(statLine.indexOf('(') + 1, commEnd)
            val fields = statLine.substring(commEnd + 2).split(Regex("\\s+"))
            if (fields.size < 13) continue

            val procTotal = parseLongSafe(fields[11]) + parseLongSafe(fields[12])
            newSnapshot[pid] = procTotal

            if (!cpuSnapshotReady) continue
            val prev = pidJiffies[pid]
            if (prev == null || totalDelta <= 0) continue
            val procDelta = procTotal - prev
            if (procDelta <= 0) continue
            val pct = procDelta * 100f / totalDelta
            if (pct < 0.01f || comm.contains(OWN_PACKAGE)) continue

            val cmdline = readNode("/proc/$pid/cmdline")
            val name = if (cmdline.isEmpty()) {
                comm
            } else {
                cmdline.replace('\u0000', ' ').trim().split(" ")[0]
            }
            result.add(AppCpuInfo(name, pct, pid))
        }

        pidJiffies.clear()
        pidJiffies.putAll(newSnapshot)
        cpuSnapshotReady = true
        return result.sortedByDescending { it.cpuPercentage }
    }

    fun getTaskManagerEntries(ctx: Context, elapsedSecs: Double): List<ProcessEntry> {
        val procs = runningProcesses(ctx) ?: return emptyList()
        val elapsed = if (elapsedSecs <= 0) 1.0 else elapsedSecs

        val cpuMap = getRunningAppsByCpu().associate { it.pid to it.cpuPercentage }
        val seenUids = HashSet<Int>()
        val result = ArrayList<ProcessEntry>()

        for (proc in procs) {
            if (proc.processName.contains(OWN_PACKAGE)) continue
            val entry = ProcessEntry(
                proc.processName, proc.processName.substringBefore(':'),
                proc.pid, proc.uid, proc.pkgList, cpuMap[proc.pid] ?: 0f
            )

            if (seenUids.add(proc.uid)) {
                val rxNow = TrafficStats.getUidRxBytes(proc.uid)
                val txNow = TrafficStats.getUidTxBytes(proc.uid)
                val prev = uidNetCache[proc.uid]
                if (prev != null && rxNow >= 0 && txNow >= 0) {
                    entry.rxKb = max(rxNow - prev[0], 0) / elapsed / 1024.0
                    entry.txKb = max(txNow - prev[1], 0) / elapsed / 1024.0
                }
                if (rxNow >= 0 && txNow >= 0) uidNetCache[proc.uid] = longArrayOf(rxNow, txNow)
            } else {
                // Traffic is accounted per uid, processes of the same app share the numbers
                result.firstOrNull { it.uid == proc.uid }?.let {
                    entry.rxKb = it.rxKb
                    entry.txKb = it.txKb
                }
            }

            entry.isFrozen = isPackageFrozen(ctx, entry.packageName)
            result.add(entry)
        }
        return result.sortedByDescending { it.cpuPercent }
    }

    fun enrichWithMemory(ctx: Context, entries: List<ProcessEntry>) {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val limited = entries.take(40)
        val pss = pssMb(am, IntArray(limited.size) { limited[it].pid }) ?: return
        limited.forEachIndexed { i, entry ->
            pss.getOrNull(i)?.let { entry.ramMb = it }
        }
    }

    fun killProcess(ctx: Context, entry: ProcessEntry) {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val targets = entry.pkgList?.takeIf { it.isNotEmpty() } ?: arrayOf(entry.packageName)
        for (pkg in targets) {
            if (pkg.isEmpty()) continue
            try {
                am.forceStopPackage(pkg)
            } catch (e: Exception) {
                try {
                    am.killBackgroundProcesses(pkg)
                } catch (ignored: Exception) {
                }
            }
        }
    }

    fun freezePackage(ctx: Context, packageName: String): Boolean =
        setEnabledSetting(ctx, packageName, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER)

    fun unfreezePackage(ctx: Context, packageName: String): Boolean =
        setEnabledSetting(ctx, packageName, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    private fun setEnabledSetting(ctx: Context, packageName: String, state: Int): Boolean {
        if (packageName.isEmpty()) return false
        return try {
            ctx.packageManager.setApplicationEnabledSetting(packageName, state, 0)
            true
        } catch (e: Exception) {
            Log.e(TAG, "setApplicationEnabledSetting($state) failed: $packageName", e)
            false
        }
    }

    fun isPackageFrozen(ctx: Context, packageName: String): Boolean {
        if (packageName.isEmpty()) return false
        return try {
            val state = ctx.packageManager.getApplicationEnabledSetting(packageName)
            state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
        } catch (e: Exception) {
            false
        }
    }

    fun killBackgroundApps(ctx: Context): Int {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return 0
        var killed = 0
        for (proc in am.runningAppProcesses.orEmpty()) {
            if (proc.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE) continue
            if (proc.processName.contains(OWN_PACKAGE)) continue
            val targets = proc.pkgList?.takeIf { it.isNotEmpty() } ?: arrayOf(proc.processName)
            for (pkg in targets) {
                if (pkg.isEmpty()) continue
                try {
                    am.killBackgroundProcesses(pkg)
                    killed++
                } catch (ignored: Exception) {
                }
            }
        }
        return killed
    }

    // ── System CPU usage ──────────────────────────────────────────────────────

    @Synchronized
    fun getSystemCpuUsage(): Int {
        val parts = readNodeLines("/proc/stat").firstOrNull()?.trim()?.split(Regex("\\s+"))
            ?: return 0
        if (parts.size < 8) return 0
        val values = (1..7).map { parseLongSafe(parts[it]) }
        val idle = values[3]
        val total = values.sum()
        val totalDelta = total - lastCpuTime
        val idleDelta = idle - lastIdleTime
        lastCpuTime = total
        lastIdleTime = idle
        if (totalDelta <= 0) return 0
        return (100 * (totalDelta - idleDelta) / totalDelta).coerceIn(0, 100).toInt()
    }

    // ── Internal helpers ──────────────────────────────────────────────────────

    private fun readTotalJiffies(): Long {
        val parts = readNodeLines("/proc/stat").firstOrNull()?.trim()?.split(Regex("\\s+"))
            ?: return 1
        return parts.drop(1).sumOf { parseLongSafe(it) }.takeIf { it > 0 } ?: 1
    }

    private val thermalZones: Map<String, String> by lazy {
        File(THERMAL_PATH).listFiles { f -> f.name.startsWith("thermal_zone") }
            ?.associate { readNode(it.path + "/type") to it.path }
            .orEmpty()
    }

    /** Zone indexes depend on probe order, so zones are looked up by their type. */
    private fun thermalZonePath(type: String) = thermalZones[type] ?: "$THERMAL_PATH/missing"

    private fun readThermalZoneC(type: String): Double {
        val raw = parseLongSafe(readNode(thermalZonePath(type) + "/temp"))
        if (raw <= 0) return 0.0
        val tempC = if (raw > 1000) raw / 1000.0 else raw.toDouble()
        return if (tempC > 5 && tempC < 150) tempC else 0.0
    }

    private fun parseMemKb(line: String) = line.filter { it.isDigit() }.toLongOrNull() ?: 0L

    // ── Public I/O primitives ─────────────────────────────────────────────────

    fun readNode(path: String): String = try {
        File(path).bufferedReader().use { it.readLine() }?.trim().orEmpty()
    } catch (e: IOException) {
        ""
    }

    fun readNodeLines(path: String): List<String> = try {
        File(path).readLines()
    } catch (e: IOException) {
        emptyList()
    }

    fun writeNode(path: String, value: String): Boolean = try {
        File(path).writeText(value)
        true
    } catch (e: IOException) {
        Log.e(TAG, "writeNode failed: $path", e)
        false
    }

    fun parseLongSafe(s: String?): Long = s?.trim()?.toLongOrNull() ?: 0L
}
