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

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.ListPreference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.LayoutPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.KernelManagerUtils.Profile
import org.lineageos.settings.kernelmanager.ui.LiveGraphView
import kotlin.math.abs

class KernelManagerFragment : SettingsBasePreferenceFragment() {
    private val uiHandler = Handler(Looper.getMainLooper())

    /** One dashboard tile: the readout, its graph and the screen it opens. */
    private class Tile(
        val root: View,
        val value: TextView,
        val sub: TextView,
        val tag: TextView,
        val graph: LiveGraphView
    )

    private lateinit var cpu: Tile
    private lateinit var gpu: Tile
    private lateinit var ram: Tile
    private lateinit var storage: Tile
    private lateinit var net: Tile
    private lateinit var battery: Tile

    private var profileButtons = emptyMap<Profile, TextView>()
    private var profileCaption: TextView? = null

    private val netRate = NetRateTracker()
    private val diskRate = DiskRateTracker()

    private val overlayPermissionRequest =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val pref = findPreference<SwitchPreferenceCompat>(KEY_GAMING_OVERLAY_TOGGLE)
            if (Settings.canDrawOverlays(requireActivity())) {
                pref?.isChecked = true
                requireActivity().startService(Intent(requireActivity(), OverlayService::class.java))
            } else {
                pref?.isChecked = false
                Toast.makeText(
                    requireActivity(), "Overlay permission denied", Toast.LENGTH_SHORT
                ).show()
            }
        }

    private val pollDispatch = Runnable { BaseMetricActivity.bgExecutor.execute(::pollMetrics) }

    private fun pollMetrics() {
        val cpuCount = KernelManagerUtils.getCpuCount()
        var cpuFreqSum = 0L
        for (i in 0 until cpuCount) {
            val freq = KernelManagerUtils.getCpuFreq(i)
            cpuFreqSum += freq
            KernelManagerUtils.updateCpuCache(i, freq)
        }
        val avgCpuMhz = cpuFreqSum / cpuCount / 1000.0
        val cpuLoad = KernelManagerUtils.getSystemCpuUsage()
        KernelManagerUtils.updateCpuLoadCache(cpuLoad.toFloat())
        val cpuTemp = KernelManagerUtils.getCpuTemperature().substringBefore(" /")

        val gpuFreq = KernelManagerUtils.getGpuFreq()
        KernelManagerUtils.updateGpuCache(gpuFreq)
        val gpuLoad = KernelManagerUtils.getGpuBusyPercentage()
        val gpuTemp = KernelManagerUtils.getGpuTemperature()

        val mem = KernelManagerUtils.getMemInfo()
        KernelManagerUtils.updateRamCache(mem[1].toFloat())
        val memPct = if (mem[0] > 0) (mem[1] * 100 / mem[0]).toInt() else 0

        val traffic = KernelManagerUtils.getNetworkTrafficBytes()
        val netPrimed = netRate.isPrimed
        val (rxKb, txKb) = netRate.update(traffic[0], traffic[1])
        KernelManagerUtils.updateNetCache(rxKb.toFloat(), txKb.toFloat())

        val (readKbps, writeKbps) = diskRate.update(KernelManagerUtils.getRawDiskSectors())
        KernelManagerUtils.updateStorageCache(readKbps.toFloat(), writeKbps.toFloat())

        val batt = KernelManagerUtils.getBatteryMetrics()
        val battLevel = KernelManagerUtils.getBatteryPercentage()
        val battCurrent = abs(batt.currentMa).toFloat()
        KernelManagerUtils.updateBatteryCurrentCache(battCurrent)

        uiHandler.post {
            if (!isResumed) return@post

            cpu.value.text = String.format("%.2f GHz", avgCpuMhz / 1000.0)
            cpu.sub.text = "$cpuLoad% · $cpuTemp"
            cpu.graph.updateValue(cpuLoad.toFloat())

            gpu.value.text = String.format("%.0f MHz", gpuFreq / 1_000_000f)
            gpu.sub.text = "$gpuLoad% · $gpuTemp"
            gpu.graph.updateValue(gpuFreq)

            ram.value.text = String.format("%.1f GB", mem[1] / 1_048_576.0)
            ram.sub.text = String.format("%d%% of %.1f GB", memPct, mem[0] / 1_048_576.0)
            ram.graph.updateValue(mem[1])

            storage.value.text = formatKbps((readKbps + writeKbps).toDouble())
            storage.sub.text = "R ${formatKbps(readKbps.toDouble())} · W ${formatKbps(writeKbps.toDouble())}"
            storage.graph.updateValue(readKbps + writeKbps)

            net.value.text = if (netPrimed) formatKbps(rxKb + txKb) else "—"
            net.sub.text = if (netPrimed) {
                "↓ ${formatKbps(rxKb)} · ↑ ${formatKbps(txKb)}"
            } else {
                "Measuring…"
            }
            net.graph.updateValue((rxKb + txKb).toFloat())

            battery.value.text = "$battLevel%"
            battery.sub.text = String.format("%.0f mA · %.1f°C", battCurrent, batt.tempC)
            battery.tag.text = batt.status
            battery.graph.updateValue(battCurrent)
        }

        uiHandler.postDelayed(pollDispatch, POLL_INTERVAL_MS)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.kernel_manager_settings, rootKey)

        findPreference<LayoutPreference>(KEY_DASHBOARD_HEADER)?.let { bindDashboard(it) }

        setupGamingOverlayToggle()
        setupCpuGovernor()
        setupGpuGovernor()
        setupIoDropdown()
        setupTcpDropdown()
        setupApplyOnBootToggle()
    }

    private fun bindDashboard(header: LayoutPreference) {
        val grid = header.findViewById<GridLayout>(R.id.tile_grid)

        fun tile(title: String, icon: Int, color: Int, details: Class<*>): Tile {
            val root = layoutInflater.inflate(R.layout.item_metric_tile, grid, false)
            root.findViewById<TextView>(R.id.tile_title).text = title
            root.findViewById<ImageView>(R.id.tile_icon).apply {
                setImageResource(icon)
                setColorFilter(requireContext().getColor(color))
            }
            val graph = root.findViewById<LiveGraphView>(R.id.tile_graph).apply {
                setCompact(true)
                setGraphColor(requireContext().getColor(color))
            }
            root.setOnClickListener { startActivity(Intent(requireActivity(), details)) }
            grid.addView(root)
            return Tile(
                root, root.findViewById(R.id.tile_value), root.findViewById(R.id.tile_sub),
                root.findViewById(R.id.tile_tag), graph
            )
        }

        cpu = tile("CPU", R.drawable.ic_km_cpu, R.color.km_cpu, CpuDetailsActivity::class.java)
        gpu = tile("GPU", R.drawable.ic_km_gpu, R.color.km_gpu, GpuDetailsActivity::class.java)
        ram = tile("Memory", R.drawable.ic_km_ram, R.color.km_ram, RamDetailsActivity::class.java)
        storage = tile(
            "Storage", R.drawable.ic_km_storage, R.color.km_storage,
            StorageDetailsActivity::class.java
        )
        net = tile("Network", R.drawable.ic_km_net, R.color.km_net, NetworkDetailsActivity::class.java)
        battery = tile(
            "Battery", R.drawable.ic_km_battery, R.color.km_battery,
            BatteryDetailsActivity::class.java
        )

        cpu.graph.setMaxScale(100)
        storage.graph.setAutoScale(10_240L)
        net.graph.setAutoScale(1_024L)
        battery.graph.setAutoScale(1_000L)
        battery.tag.visibility = View.VISIBLE

        BaseMetricActivity.bgExecutor.execute {
            val gpuMax = KernelManagerUtils.getGpuMaxFreq()
            val memTotal = KernelManagerUtils.getMemInfo()[0]
            val history = listOf(
                cpu to KernelManagerUtils.getCpuLoadCache(),
                gpu to KernelManagerUtils.getGpuCache(),
                ram to KernelManagerUtils.getRamCache(),
                battery to KernelManagerUtils.getBatteryCurrentCache()
            )
            val netRx = KernelManagerUtils.getNetRxCache()
            val netTx = KernelManagerUtils.getNetTxCache()
            val diskR = KernelManagerUtils.getStorageReadCache()
            val diskW = KernelManagerUtils.getStorageWriteCache()
            uiHandler.post {
                gpu.graph.setMaxScale(gpuMax)
                ram.graph.setMaxScale(memTotal)
                history.forEach { (tile, data) -> tile.graph.setDataPoints(data) }
                net.graph.setDataPoints(FloatArray(minOf(netRx.size, netTx.size)) { netRx[it] + netTx[it] })
                storage.graph.setDataPoints(FloatArray(minOf(diskR.size, diskW.size)) { diskR[it] + diskW[it] })
            }
        }

        val actions = header.findViewById<LinearLayout>(R.id.action_container)
        addAction(
            actions, R.drawable.ic_km_tasks, "Task Manager",
            "Running apps with RAM, network, freeze and kill", ProcessManagerActivity::class.java
        )
        addAction(
            actions, R.drawable.ic_km_wake, "Wake locks",
            "What keeps the device from sleeping", WakeLockDetailsActivity::class.java
        )

        profileCaption = header.findViewById(R.id.txt_profile_caption)
        profileButtons = mapOf(
            Profile.BATTERY to header.findViewById(R.id.profile_btn_battery),
            Profile.BALANCED to header.findViewById(R.id.profile_btn_balanced),
            Profile.PERFORMANCE to header.findViewById(R.id.profile_btn_performance)
        )
        setupProfileRow()
    }

    private fun addAction(parent: LinearLayout, icon: Int, title: String, subtitle: String, target: Class<*>) {
        val row = layoutInflater.inflate(R.layout.item_action_row, parent, false)
        row.findViewById<ImageView>(R.id.action_icon).setImageResource(icon)
        row.findViewById<TextView>(R.id.action_title).text = title
        row.findViewById<TextView>(R.id.action_subtitle).text = subtitle
        row.setOnClickListener { startActivity(Intent(requireActivity(), target)) }
        parent.addView(row)
    }

    // ── Gaming HUD toggle ─────────────────────────────────────────────────────

    private fun setupGamingOverlayToggle() {
        val pref = findPreference<SwitchPreferenceCompat>(KEY_GAMING_OVERLAY_TOGGLE) ?: return

        pref.isChecked = OverlayService.isRunning
        pref.setOnPreferenceChangeListener { _, newValue ->
            val activity = requireActivity()
            if (newValue as Boolean) {
                if (!Settings.canDrawOverlays(activity)) {
                    overlayPermissionRequest.launch(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + activity.packageName)
                        )
                    )
                    return@setOnPreferenceChangeListener false
                }
                activity.startService(Intent(activity, OverlayService::class.java))
            } else {
                activity.stopService(Intent(activity, OverlayService::class.java))
            }
            true
        }
    }

    // ── Performance profile selector ──────────────────────────────────────────

    private fun setupProfileRow() {
        profileButtons.forEach { (profile, button) ->
            button.setOnClickListener { applyProfile(profile) }
        }
        refreshProfile()
    }

    /** Reads the active governors and updates the selector and its caption. */
    private fun refreshProfile() {
        BaseMetricActivity.bgExecutor.execute {
            val cpuGov = KernelManagerUtils.getCurrentCpuGovernor()
            val gpuGov = KernelManagerUtils.getCurrentGpuGovernor()
            uiHandler.post {
                highlightActiveProfile(Profile.forCpuGovernor(cpuGov))
                profileCaption?.text = "CPU $cpuGov · GPU $gpuGov"
            }
        }
    }

    private fun applyProfile(profile: Profile) {
        val appContext = requireContext().applicationContext
        BaseMetricActivity.bgExecutor.execute {
            val (cpuGov, gpuGov) = KernelManagerUtils.applyProfile(profile)
            if (cpuGov != null || gpuGov != null) {
                cpuGov?.let { KernelManagerPrefs.setCpuGovernor(appContext, it) }
                gpuGov?.let { KernelManagerPrefs.setGpuGovernor(appContext, it) }
                KernelManagerPrefs.setActiveProfile(appContext, profile.key)
            }
            uiHandler.post {
                if (!isAdded) return@post
                refreshProfile()
                refreshGovernorSummaries()
            }
        }
    }

    private fun highlightActiveProfile(active: Profile?) {
        val ctx = context ?: return
        profileButtons.forEach { (profile, button) ->
            if (profile == active) {
                button.setBackgroundResource(R.drawable.km_segment_selected)
                button.setTextColor(ctx.getColor(R.color.km_on_primary))
            } else {
                button.background = null
                button.setTextColor(ctx.getColor(R.color.km_on_surface))
            }
        }
    }

    // ── Governor / tunable dropdowns ──────────────────────────────────────────

    /** Re-reads both governor prefs, after a profile switch changed them behind their back. */
    private fun refreshGovernorSummaries() {
        listOf(
            KEY_CPU_GOVERNOR to KernelManagerUtils::getCurrentCpuGovernor,
            KEY_GPU_GOVERNOR to KernelManagerUtils::getCurrentGpuGovernor
        ).forEach { (key, read) ->
            val pref = findPreference<ListPreference>(key) ?: return@forEach
            BaseMetricActivity.bgExecutor.execute {
                val governor = read()
                uiHandler.post {
                    pref.value = governor
                    pref.summary = governor
                }
            }
        }
    }

    /**
     * Fills a list preference from sysfs in the background. Selecting an entry runs
     * [apply] in the background too, the summary is only updated when it succeeded.
     */
    private fun setUpDropdown(
        key: String,
        options: () -> List<String>,
        current: () -> String,
        summary: (String) -> String = { it },
        apply: (Context, String) -> Boolean,
        onApplied: (String) -> Unit = {}
    ) {
        val pref = findPreference<ListPreference>(key) ?: return
        val appContext = requireContext().applicationContext

        BaseMetricActivity.bgExecutor.execute {
            val entries = options().toTypedArray<CharSequence>()
            val active = current()
            uiHandler.post {
                pref.entries = entries
                pref.entryValues = entries
                pref.value = active
                pref.summary = summary(active)
            }
        }
        pref.setOnPreferenceChangeListener { _, newValue ->
            val selection = newValue as String
            BaseMetricActivity.bgExecutor.execute {
                if (apply(appContext, selection)) {
                    uiHandler.post {
                        pref.summary = summary(selection)
                        onApplied(selection)
                    }
                }
            }
            true
        }
    }

    private fun setupCpuGovernor() = setUpDropdown(
        KEY_CPU_GOVERNOR,
        KernelManagerUtils::getAvailableCpuGovernors,
        KernelManagerUtils::getCurrentCpuGovernor,
        apply = { ctx, governor ->
            KernelManagerUtils.setCpuGovernor(governor).also { ok ->
                if (ok) {
                    KernelManagerPrefs.setCpuGovernor(ctx, governor)
                    KernelManagerPrefs.setActiveProfile(ctx, "custom")
                }
            }
        },
        onApplied = { refreshProfile() }
    )

    private fun setupGpuGovernor() = setUpDropdown(
        KEY_GPU_GOVERNOR,
        KernelManagerUtils::getAvailableGpuGovernors,
        KernelManagerUtils::getCurrentGpuGovernor,
        apply = { ctx, governor ->
            KernelManagerUtils.setGpuGovernor(governor).also { ok ->
                if (ok) {
                    KernelManagerPrefs.setGpuGovernor(ctx, governor)
                    KernelManagerPrefs.setActiveProfile(ctx, "custom")
                }
            }
        },
        onApplied = { refreshProfile() }
    )

    private fun setupIoDropdown() = setUpDropdown(
        KEY_IO_SCHEDULER,
        KernelManagerUtils::getAvailableIoSchedulers,
        KernelManagerUtils::getCurrentIoScheduler,
        summary = { it.uppercase() },
        apply = { ctx, scheduler ->
            KernelManagerUtils.setIoScheduler(scheduler).also { ok ->
                if (ok) KernelManagerPrefs.setIoScheduler(ctx, scheduler)
            }
        }
    )

    private fun setupTcpDropdown() = setUpDropdown(
        KEY_TCP_CHOOSER,
        KernelManagerUtils::getAvailableTcpCongestion,
        KernelManagerUtils::getCurrentTcpCongestion,
        summary = { it.uppercase() },
        apply = { _, algorithm -> KernelManagerUtils.setTcpCongestion(algorithm) }
    )

    private fun setupApplyOnBootToggle() {
        val pref = findPreference<SwitchPreferenceCompat>(KEY_APPLY_ON_BOOT) ?: return
        pref.isChecked = KernelManagerPrefs.isApplyOnBootEnabled(requireActivity())
        pref.setOnPreferenceChangeListener { _, newValue ->
            KernelManagerPrefs.setApplyOnBoot(requireActivity(), newValue as Boolean)
            true
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        uiHandler.post(pollDispatch)

        findPreference<SwitchPreferenceCompat>(KEY_GAMING_OVERLAY_TOGGLE)?.isChecked =
            OverlayService.isRunning
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(pollDispatch)
    }

    private companion object {
        const val KEY_DASHBOARD_HEADER = "kernel_dashboard_graphs"
        const val KEY_IO_SCHEDULER = "io_scheduler_selector"
        const val KEY_TCP_CHOOSER = "tcp_congestion_selector"
        const val KEY_CPU_GOVERNOR = "cpu_governor_selector"
        const val KEY_GPU_GOVERNOR = "gpu_governor_selector"
        const val KEY_GAMING_OVERLAY_TOGGLE = "gaming_overlay_toggle"
        const val KEY_APPLY_ON_BOOT = "apply_on_boot_toggle"

        const val POLL_INTERVAL_MS = 1_000L
    }
}
