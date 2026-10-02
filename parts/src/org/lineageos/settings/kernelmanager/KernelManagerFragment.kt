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
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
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
import kotlin.math.roundToInt

class KernelManagerFragment : SettingsBasePreferenceFragment() {
    private val uiHandler = Handler(Looper.getMainLooper())

    /** One dashboard tile: the card itself, its graph and the parts the flashback themes restyle. */
    private class Card(
        val root: View,
        val graph: LiveGraphView,
        val iconContainer: FrameLayout,
        val iconLetter: TextView,
        val title: TextView,
        val subtitle: TextView?,
        val details: Class<*>
    )

    private lateinit var cpu: Card
    private lateinit var ram: Card
    private lateinit var gpu: Card
    private lateinit var net: Card
    private lateinit var storage: Card
    private lateinit var battery: Card
    private var cards = emptyList<Card>()

    private var txtNetSubtext: TextView? = null
    private var txtStorageSubtext: TextView? = null
    private var txtBatterySubtext: TextView? = null

    private var profileButtons = emptyMap<Profile, TextView>()
    private var btnTaskManager: TextView? = null
    private var btnWakeLock: TextView? = null

    private var currentTheme = KernelManagerTheme.MODERN

    /** The profile matching the active CPU governor, kept to restyle the pills after theming. */
    private var activeProfile: Profile? = null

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
                    requireActivity(), "Overlay permission denied — HUD cannot be shown",
                    Toast.LENGTH_SHORT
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
        val avgCpuFreq = cpuFreqSum / cpuCount

        val gpuFreq = KernelManagerUtils.getGpuFreq()
        KernelManagerUtils.updateGpuCache(gpuFreq)

        val mem = KernelManagerUtils.getMemInfo()
        KernelManagerUtils.updateRamCache(mem[1].toFloat())

        val traffic = KernelManagerUtils.getNetworkTrafficBytes()
        val netPrimed = netRate.isPrimed
        val (rxKb, txKb) = netRate.update(traffic[0], traffic[1])
        val combinedKb = rxKb + txKb
        val netLabel = when {
            !netPrimed -> "Measuring…"
            combinedKb >= 1024 -> String.format("↓↑ %.2f MB/s", combinedKb / 1024.0)
            else -> String.format("↓↑ %.0f KB/s", combinedKb)
        }
        KernelManagerUtils.updateNetCache(rxKb.toFloat(), txKb.toFloat())

        val (readKbps, writeKbps) = diskRate.update(KernelManagerUtils.getRawDiskSectors())
        val storageKbps = readKbps + writeKbps
        val storageLabel = if (storageKbps >= 1024) {
            String.format("R+W %.1f MB/s", storageKbps / 1024.0)
        } else {
            String.format("R+W %d KB/s", storageKbps)
        }
        KernelManagerUtils.updateStorageCache(readKbps.toFloat(), writeKbps.toFloat())

        val batt = KernelManagerUtils.getBatteryMetrics()
        val battCurrentMa = abs(batt.currentMa).toFloat()
        KernelManagerUtils.updateBatteryCurrentCache(battCurrentMa)
        val battLabel = String.format("%.0f mA  %s", battCurrentMa, batt.status)

        uiHandler.post {
            if (!isResumed) return@post

            cpu.graph.updateValue(avgCpuFreq)
            gpu.graph.updateValue(gpuFreq)
            ram.graph.updateValue(mem[1])
            net.graph.updateValue(combinedKb.toFloat())
            storage.graph.updateValue(storageKbps)
            battery.graph.updateValue(battCurrentMa)

            txtNetSubtext?.text = netLabel
            txtStorageSubtext?.text = storageLabel
            txtBatterySubtext?.text = battLabel
        }

        uiHandler.postDelayed(pollDispatch, POLL_INTERVAL_MS)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.kernel_manager_settings, rootKey)

        currentTheme = KernelManagerPrefs.getUiTheme(requireActivity())

        findPreference<LayoutPreference>(KEY_DASHBOARD_HEADER)?.let { bindDashboard(it) }

        setupThemeSelector()
        setupGamingOverlayToggle()
        setupCpuGovernor()
        setupGpuGovernor()
        setupIoDropdown()
        setupTcpDropdown()
        setupApplyOnBootToggle()
    }

    private fun bindDashboard(header: LayoutPreference) {
        fun <T : View> find(id: Int): T = header.findViewById(id)

        fun card(
            root: Int, graph: Int, icon: Int, letter: Int, title: Int, subtitle: Int?,
            details: Class<*>
        ) = Card(
            find(root), find(graph), find(icon), find(letter), find(title),
            subtitle?.let { find<TextView>(it) }, details
        )

        cpu = card(
            R.id.card_cpu_trigger, R.id.summary_cpu_graph, R.id.icon_container_cpu,
            R.id.icon_letter_cpu, R.id.title_cpu, R.id.subtitle_cpu, CpuDetailsActivity::class.java
        )
        ram = card(
            R.id.card_ram_trigger, R.id.summary_memory_graph, R.id.icon_container_ram,
            R.id.icon_letter_ram, R.id.title_ram, R.id.subtitle_ram, RamDetailsActivity::class.java
        )
        gpu = card(
            R.id.card_gpu_trigger, R.id.summary_gpu_graph, R.id.icon_container_gpu,
            R.id.icon_letter_gpu, R.id.title_gpu, R.id.subtitle_gpu, GpuDetailsActivity::class.java
        )
        net = card(
            R.id.card_network_trigger, R.id.summary_network_graph, R.id.icon_container_net,
            R.id.icon_letter_net, R.id.title_net, null, NetworkDetailsActivity::class.java
        )
        storage = card(
            R.id.card_storage_trigger, R.id.summary_storage_graph, R.id.icon_container_storage,
            R.id.icon_letter_storage, R.id.title_storage, null, StorageDetailsActivity::class.java
        )
        battery = card(
            R.id.card_battery_trigger, R.id.summary_battery_graph, R.id.icon_container_battery,
            R.id.icon_letter_battery, R.id.title_battery, null, BatteryDetailsActivity::class.java
        )
        cards = listOf(cpu, gpu, ram, net, storage, battery)

        txtNetSubtext = find(R.id.txt_net_subtext)
        txtStorageSubtext = find(R.id.txt_storage_subtext)
        txtBatterySubtext = find(R.id.txt_battery_subtext)

        profileButtons = mapOf(
            Profile.BATTERY to find(R.id.profile_btn_battery),
            Profile.BALANCED to find(R.id.profile_btn_balanced),
            Profile.PERFORMANCE to find(R.id.profile_btn_performance)
        )

        // The dashboard summary graphs keep their corner label, this is the compact
        // "glance" view where the number is the only readout.
        BaseMetricActivity.bgExecutor.execute {
            val cpuMax = KernelManagerUtils.getCpuMaxFreq(0)
            val gpuMax = KernelManagerUtils.getGpuMaxFreq()
            val memTotal = KernelManagerUtils.getMemInfo()[0]

            uiHandler.post {
                cpu.graph.configure(cpuMax, "#00E676", "GHz")
                gpu.graph.configure(gpuMax, "#D500F9", "MHz")
                ram.graph.configure(memTotal, "#00B0FF", "GB")
                net.graph.configure(10_240L, "#FF9100", "MB/s")
                storage.graph.configure(500_000L, "#00A876", "MB/s")
                battery.graph.configure(3_000L, "#C9A400", "mA")

                // Flashback theme overrides run last, after every card's normal M3 setup.
                // For MODERN this is a no-op.
                applyDashboardTheme(currentTheme)
            }
        }

        cards.forEach { c ->
            c.root.setOnClickListener { startActivity(Intent(requireActivity(), c.details)) }
        }

        btnTaskManager = find<TextView>(R.id.btn_process_manager_trigger).also {
            it.setOnClickListener {
                startActivity(Intent(requireActivity(), ProcessManagerActivity::class.java))
            }
        }
        btnWakeLock = find<TextView>(R.id.btn_wakelock_trigger).also {
            it.setTextColor(resolveThemeColor(requireContext(), android.R.attr.textColorPrimary))
            it.setOnClickListener {
                startActivity(Intent(requireActivity(), WakeLockDetailsActivity::class.java))
            }
        }

        setupProfileRow()
    }

    private fun LiveGraphView.configure(maxScale: Long, color: String, unit: String) {
        setMaxScale(maxScale)
        setGraphColor(color)
        setUnit(unit)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Screen-wide background for flashback themes. MODERN leaves this untouched.
        // The preference rows below the dashboard come from shared settingslib widgets and
        // are not restyled per theme.
        if (currentTheme.isFlashback) {
            view.setBackgroundColor(currentTheme.backgroundColor)
            listView?.setBackgroundColor(currentTheme.backgroundColor)
        }
    }

    // ── Flashback dashboard theming ──────────────────────────────────────────

    /**
     * Applies a flashback theme's palette to every dashboard card, its graph, and the
     * pill buttons. Does nothing for MODERN, whose look comes from the static drawables
     * and the per-metric colors set in bindDashboard().
     */
    private fun applyDashboardTheme(theme: KernelManagerTheme) {
        if (!theme.isFlashback || context == null) return

        // Material Classic gets its two-tone Blue/Teal alternation across cards, Holo and
        // Gingerbread stay monochrome, matching how those UIs actually looked.
        val accentA = theme.primaryAccent
        val accentB = if (theme == KernelManagerTheme.MATERIAL_CLASSIC) {
            theme.secondaryAccent
        } else {
            theme.primaryAccent
        }

        styleCard(theme, cpu, accentA)
        styleCard(theme, ram, accentB)
        styleCard(theme, gpu, accentA)
        styleCard(theme, net, accentB)
        styleCard(theme, storage, accentA)
        styleCard(theme, battery, accentB)

        btnTaskManager?.let { setPillSelected(it, true) }
        btnWakeLock?.let { setPillSelected(it, false) }

        highlightActiveProfile(activeProfile)
    }

    private fun styleCard(theme: KernelManagerTheme, card: Card, accentColor: Int) {
        val density = resources.displayMetrics.density

        card.root.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(theme.cardColor)
            cornerRadius = theme.cardCornerRadiusDp * density
            if (theme.cardBorderColor != 0) {
                setStroke((theme.cardBorderWidthDp * density).roundToInt(), theme.cardBorderColor)
            }
        }
        card.root.elevation = theme.cardElevationDp * density

        // Tonal circle at a period-plausible opacity, a touch stronger on Material
        // Classic's white cards since the same alpha reads differently on opposite
        // brightness backgrounds.
        val alpha = if (theme == KernelManagerTheme.MATERIAL_CLASSIC) 30 else 55
        card.iconContainer.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((alpha shl 24) or (accentColor and 0x00FFFFFF))
        }
        card.iconLetter.setTextColor(accentColor)
        card.title.setTextColor(theme.primaryTextColor)
        card.subtitle?.setTextColor(theme.secondaryTextColor)

        card.graph.setGraphColor(KernelManagerTheme.toHex(accentColor))
        card.graph.setCornerRadius(theme.cardCornerRadiusDp)
    }

    // ── Theme selector ────────────────────────────────────────────────────────

    private fun setupThemeSelector() {
        val pref = findPreference<ListPreference>(KEY_UI_THEME_SELECTOR) ?: return

        pref.entries = KernelManagerTheme.entries.map { it.label }.toTypedArray()
        pref.entryValues = KernelManagerTheme.entries.map { it.name }.toTypedArray()
        pref.value = currentTheme.name
        pref.summary = currentTheme.label

        pref.setOnPreferenceChangeListener { _, newValue ->
            KernelManagerPrefs.setUiTheme(
                requireActivity(), KernelManagerTheme.fromPrefsValue(newValue as String)
            )
            // Deferred: this callback runs from inside the ListPreference's dialog-dismiss
            // handling, and recreate() before that transaction settled can crash with a
            // FragmentManager state loss exception.
            uiHandler.post { activity?.recreate() }
            true
        }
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

    // ── Performance Profile pill row ─────────────────────────────────────────

    private fun setupProfileRow() {
        if (profileButtons.isEmpty()) return

        profileButtons.forEach { (profile, button) ->
            button.setOnClickListener { applyProfile(profile) }
        }

        BaseMetricActivity.bgExecutor.execute {
            val current = Profile.forCpuGovernor(KernelManagerUtils.getCurrentCpuGovernor())
            uiHandler.post { highlightActiveProfile(current) }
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
            uiHandler.post { highlightActiveProfile(profile) }
        }
    }

    private fun highlightActiveProfile(active: Profile?) {
        activeProfile = active
        profileButtons.forEach { (profile, button) -> setPillSelected(button, profile == active) }
    }

    /**
     * Handles both the M3 pill style (static drawables + theme-resolved unselected text
     * color) and, when a flashback theme is active, a programmatically built pill matching
     * that theme's palette and corner radius instead.
     */
    private fun setPillSelected(pill: TextView, selected: Boolean) {
        val theme = currentTheme
        if (theme.isFlashback) {
            val density = resources.displayMetrics.density
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = theme.cardCornerRadiusDp * density
            }
            if (selected) {
                bg.setColor(theme.primaryAccent)
                pill.setTextColor(
                    if (theme == KernelManagerTheme.MATERIAL_CLASSIC) 0xFFFFFFFF.toInt()
                    else 0xFF000000.toInt()
                )
            } else {
                bg.setColor(theme.cardColor)
                // Holo's real button style used a colored outline for the unselected state
                val borderColor =
                    if (theme.cardBorderColor != 0) theme.cardBorderColor else theme.primaryAccent
                bg.setStroke(density.roundToInt(), borderColor)
                pill.setTextColor(theme.primaryTextColor)
            }
            pill.background = bg
            return
        }

        // MODERN
        pill.setBackgroundResource(
            if (selected) R.drawable.pill_button_selected else R.drawable.pill_button_unselected
        )
        if (selected) {
            pill.setTextColor(0xFFFFFFFF.toInt())
        } else {
            context?.let {
                pill.setTextColor(resolveThemeColor(it, android.R.attr.textColorPrimary))
            }
        }
    }

    private fun resolveThemeColor(ctx: Context, attr: Int): Int {
        val tv = TypedValue()
        ctx.theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    // ── Governor / tunable dropdowns ──────────────────────────────────────────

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
        onApplied = { highlightActiveProfile(Profile.forCpuGovernor(it)) }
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
        }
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
        const val KEY_UI_THEME_SELECTOR = "ui_theme_selector"

        const val POLL_INTERVAL_MS = 1_000L
    }
}
