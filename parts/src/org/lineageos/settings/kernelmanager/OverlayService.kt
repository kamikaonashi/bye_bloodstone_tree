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

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.KernelManagerUtils.Profile
import kotlin.math.hypot

/**
 * Floating gaming HUD. Shows CPU/GPU temperature, RAM usage, and battery
 * percentage in a compact bar; tapping expands to add CPU/GPU frequency and
 * a fuller RAM readout, plus governor quick-switch pills and RAM Boost.
 *
 * FPS/1% low tracking was removed: the schedstat-based approach never produced
 * reliable frame numbers across games. If frame timing is wanted again, the
 * correct approach for a system app is SurfaceFlinger's own frame statistics.
 */
class OverlayService : Service() {
    private lateinit var compact: LinearLayout
    private lateinit var expanded: LinearLayout
    private var isExpanded = false

    private lateinit var txtCpuTemp: TextView
    private lateinit var txtGpuTemp: TextView
    private lateinit var txtRam: TextView
    private lateinit var txtBattery: TextView

    private lateinit var txtCpuTempExp: TextView
    private lateinit var txtCpuFreqExp: TextView
    private lateinit var txtGpuTempExp: TextView
    private lateinit var txtGpuFreqExp: TextView
    private lateinit var txtRamExp: TextView
    private lateinit var txtBatteryExp: TextView

    private lateinit var profileButtons: Map<Profile, TextView>
    private lateinit var btnRamBoost: TextView

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams

    private val handler = Handler(Looper.getMainLooper())

    private val updateRunnable = object : Runnable {
        override fun run() {
            BaseMetricActivity.bgExecutor.execute {
                val cpuTemp = KernelManagerUtils.getCpuTemperature()
                val gpuTemp = KernelManagerUtils.getGpuTemperature()
                val cpuFreqLittle = KernelManagerUtils.getCpuFreq(CPU_CORE_LITTLE)
                val cpuFreqBig = KernelManagerUtils.getCpuFreq(CPU_CORE_BIG)
                val gpuFreq = KernelManagerUtils.getGpuFreq()
                val mem = KernelManagerUtils.getMemInfo()
                val battery = KernelManagerUtils.getBatteryPercentage()

                val ramPercent = if (mem[0] > 0) (mem[1] * 100L / mem[0]).toInt() else 0
                val ramExpanded = String.format(
                    "%.1f/%.1f GB (%d%%)", mem[1] / 1_048_576.0, mem[0] / 1_048_576.0, ramPercent
                )
                val cpuFreqExpanded = String.format(
                    "%.2f/%.2f GHz", cpuFreqLittle / 1_000_000.0, cpuFreqBig / 1_000_000.0
                )

                handler.post {
                    txtCpuTemp.text = cpuTemp
                    txtGpuTemp.text = gpuTemp
                    txtRam.text = "$ramPercent%"
                    txtBattery.text = "$battery%"

                    txtCpuTempExp.text = cpuTemp
                    txtCpuFreqExp.text = cpuFreqExpanded
                    txtGpuTempExp.text = gpuTemp
                    txtGpuFreqExp.text = String.format("%.0f MHz", gpuFreq / 1_000_000.0)
                    txtRamExp.text = ramExpanded
                    txtBatteryExp.text = "$battery%"

                    handler.postDelayed(this, TICK_MS)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true

        windowManager = getSystemService(WindowManager::class.java)
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_gaming_bar, null)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 50
        }

        bindViews()
        setupProfileButtons()
        setupRamBoostButton()
        setupTapToExpand()

        windowManager.addView(overlayView, params)
        handler.post(updateRunnable)
    }

    private fun bindViews() = with(overlayView) {
        compact = findViewById(R.id.ov_compact)
        expanded = findViewById(R.id.ov_expanded)

        txtCpuTemp = findViewById(R.id.ov_cpu_temp)
        txtGpuTemp = findViewById(R.id.ov_gpu_temp)
        txtRam = findViewById(R.id.ov_ram)
        txtBattery = findViewById(R.id.ov_battery)

        txtCpuTempExp = findViewById(R.id.ov_cpu_temp_exp)
        txtCpuFreqExp = findViewById(R.id.ov_cpu_freq_exp)
        txtGpuTempExp = findViewById(R.id.ov_gpu_temp_exp)
        txtGpuFreqExp = findViewById(R.id.ov_gpu_freq_exp)
        txtRamExp = findViewById(R.id.ov_ram_exp)
        txtBatteryExp = findViewById(R.id.ov_battery_exp)

        profileButtons = mapOf(
            Profile.BATTERY to findViewById(R.id.ov_gov_powersave),
            Profile.BALANCED to findViewById(R.id.ov_gov_schedutil),
            Profile.PERFORMANCE to findViewById(R.id.ov_gov_performance)
        )
        btnRamBoost = findViewById(R.id.ov_btn_ram_boost)
    }

    private fun setupTapToExpand() {
        val tapSlop = 8 * resources.displayMetrics.density

        val touchListener = object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - initialTouchX
                        val dy = event.rawY - initialTouchY
                        if (!moved && hypot(dx, dy) < tapSlop) return true
                        moved = true
                        params.x = initialX + dx.toInt()
                        params.y = initialY + dy.toInt()
                        windowManager.updateViewLayout(overlayView, params)
                    }
                    MotionEvent.ACTION_UP -> if (!moved) toggleExpanded()
                    else -> return false
                }
                return true
            }
        }

        compact.setOnTouchListener(touchListener)
        expanded.setOnTouchListener(touchListener)
    }

    private fun toggleExpanded() {
        isExpanded = !isExpanded
        compact.visibility = if (isExpanded) View.GONE else View.VISIBLE
        expanded.visibility = if (isExpanded) View.VISIBLE else View.GONE
        // FLAG_NOT_FOCUSABLE stays set at all times. It only governs whether this window
        // receives key events (back, volume, IME) and has no effect on touch dispatch to
        // the overlay's buttons. Clearing it on expand made the overlay steal focus from
        // the game underneath, so the back gesture got swallowed by this window.
    }

    private fun setupProfileButtons() {
        profileButtons.forEach { (profile, button) ->
            button.setOnClickListener {
                BaseMetricActivity.bgExecutor.execute {
                    val (cpu, gpu) = KernelManagerUtils.applyProfile(profile)
                    cpu?.let { KernelManagerPrefs.setCpuGovernor(this, it) }
                    gpu?.let { KernelManagerPrefs.setGpuGovernor(this, it) }
                    handler.post {
                        if (cpu != null || gpu != null) {
                            highlightProfile(profile)
                        } else {
                            Toast.makeText(
                                this, "Failed to apply: ${profile.key}", Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }

        BaseMetricActivity.bgExecutor.execute {
            val current = Profile.forCpuGovernor(KernelManagerUtils.getCurrentCpuGovernor())
            handler.post { highlightProfile(current) }
        }
    }

    private fun highlightProfile(active: Profile?) {
        profileButtons.forEach { (profile, button) ->
            button.setTextColor(if (profile == active) 0xFFFFFFFF.toInt() else 0xFF888888.toInt())
        }
    }

    private fun setupRamBoostButton() {
        btnRamBoost.setOnClickListener {
            btnRamBoost.alpha = 0.5f
            btnRamBoost.isClickable = false
            BaseMetricActivity.bgExecutor.execute {
                val killed = KernelManagerUtils.killBackgroundApps(this)
                try {
                    Thread.sleep(300)
                } catch (ignored: InterruptedException) {
                }
                val freeMb = KernelManagerUtils.getMemInfo()[2] / 1024
                handler.post {
                    btnRamBoost.alpha = 1.0f
                    btnRamBoost.isClickable = true
                    val msg = if (killed > 0) {
                        String.format("Cleared %d apps · %d MB free", killed, freeMb)
                    } else {
                        String.format("Nothing to clear · %d MB free", freeMb)
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacks(updateRunnable)
        try {
            windowManager.removeView(overlayView)
        } catch (ignored: Exception) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TICK_MS = 1_000L

        // Cores sharing a cpufreq policy run at the same frequency, so one core per
        // cluster is exact, not an approximation.
        private const val CPU_CORE_LITTLE = 0
        private const val CPU_CORE_BIG = 6

        @Volatile
        var isRunning = false
            private set
    }
}
