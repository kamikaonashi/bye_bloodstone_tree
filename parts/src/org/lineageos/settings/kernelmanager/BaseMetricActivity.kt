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

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.LayoutRes
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Base class for all Kernel Manager detail screens.
 *
 * The polling contract:
 *   1. onResume() posts the first tick to the background executor.
 *   2. onBackgroundTick() runs on the background thread, do all I/O here.
 *   3. Call postToUi() inside onBackgroundTick() to push results to the UI thread.
 *   4. At the end of onBackgroundTick(), call scheduleNextTick(delayMs) to keep
 *      polling. If you don't call it, polling stops (useful for static screens).
 *   5. onPause() cancels any pending tick so we don't poll while off-screen.
 */
abstract class BaseMetricActivity : CollapsingToolbarBaseActivity() {
    protected val uiHandler = Handler(Looper.getMainLooper())

    // Single Runnable instance, it must be the same object so removeCallbacks() works.
    private val tickDispatch = Runnable { bgExecutor.execute(::onBackgroundTick) }

    @Volatile
    private var isActive = false

    // ── Subclass contract ─────────────────────────────────────────────────────

    @get:LayoutRes
    protected abstract val layoutRes: Int

    /** Called once after inflation, on the UI thread. Do NOT do I/O here. */
    protected abstract fun onViewsReady(root: View)

    /**
     * Called on the background thread every polling interval. Do all sysfs / procfs
     * reads here, then use postToUi() to update views.
     */
    protected abstract fun onBackgroundTick()

    // ── Helpers for subclasses ────────────────────────────────────────────────

    /** Post a UI update. Safe to call from onBackgroundTick(). */
    protected fun postToUi(block: () -> Unit) {
        uiHandler.post(block)
    }

    protected fun scheduleNextTick(delayMs: Long) {
        // Only reschedule if the activity is actively on screen
        if (isActive) {
            uiHandler.postDelayed(tickDispatch, delayMs)
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LayoutInflater.from(this).inflate(layoutRes, null)
        setContentView(root)
        onViewsReady(root)
    }

    override fun onResume() {
        super.onResume()
        isActive = true
        uiHandler.post(tickDispatch) // kick first tick immediately
    }

    override fun onPause() {
        super.onPause()
        isActive = false
        uiHandler.removeCallbacks(tickDispatch)
    }

    companion object {
        /** Single-thread executor shared by all screens, kept alive for the process lifetime. */
        val bgExecutor: Executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "KernelManager-bg").apply { priority = Thread.MIN_PRIORITY }
        }
    }
}
