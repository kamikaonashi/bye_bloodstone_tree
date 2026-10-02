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

import android.app.AlertDialog
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.lineageos.settings.R

class ProcessManagerActivity : BaseMetricActivity() {
    private lateinit var summary: TextView
    private lateinit var listContainer: LinearLayout

    private var lastEntries: List<KernelManagerUtils.ProcessEntry>? = null
    private var lastTickTime = 0L
    private var ramTickCounter = RAM_TICK_COUNT

    override val layoutRes = R.layout.activity_process_manager

    override fun onViewsReady(root: View) {
        summary = root.findViewById(R.id.process_summary)
        listContainer = root.findViewById(R.id.process_list_container)
    }

    override fun onBackgroundTick() {
        val entries = refreshEntries()

        ramTickCounter++
        if (ramTickCounter >= RAM_TICK_COUNT) {
            KernelManagerUtils.enrichWithMemory(this, entries)
            ramTickCounter = 0
        } else {
            keepPreviousRam(entries)
        }

        lastEntries = entries
        postToUi { renderProcesses(entries) }
        scheduleNextTick(FAST_TICK_MS)
    }

    private fun refreshEntries(): List<KernelManagerUtils.ProcessEntry> {
        val now = System.currentTimeMillis()
        val elapsed = if (lastTickTime > 0) (now - lastTickTime) / 1000.0 else 1.0
        lastTickTime = now
        return KernelManagerUtils.getTaskManagerEntries(this, elapsed)
    }

    /** RAM is only measured every few ticks, in between the last values are carried over. */
    private fun keepPreviousRam(entries: List<KernelManagerUtils.ProcessEntry>) {
        val previous = lastEntries?.associate { it.pid to it.ramMb } ?: return
        entries.forEach { e -> previous[e.pid]?.let { e.ramMb = it } }
    }

    private fun renderProcesses(entries: List<KernelManagerUtils.ProcessEntry>) {
        listContainer.removeAllViews()
        summary.text = "${entries.size} processes, busiest first"

        for (e in entries.take(MAX_ROWS)) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_task_row, listContainer, false)

            row.findViewById<TextView>(R.id.task_proc_name).apply {
                text = e.processName
                alpha = if (e.isFrozen) 0.45f else 1.0f
            }

            val ram = when {
                e.ramMb <= 0 -> "RAM —"
                e.ramMb >= 1024 -> String.format("%.1f GB", e.ramMb / 1024.0)
                else -> String.format("%.0f MB", e.ramMb)
            }
            val net = e.rxKb + e.txKb
            val cpu = String.format("%.1f%% CPU", e.cpuPercent)
            row.findViewById<TextView>(R.id.task_info).text =
                if (net >= 0.5) "$cpu  ·  $ram  ·  ↕ ${formatKbps(net)}" else "$cpu  ·  $ram"

            row.findViewById<View>(R.id.task_btn_kill).setOnClickListener { confirmKill(e) }

            row.findViewById<TextView>(R.id.task_btn_freeze).apply {
                text = if (e.isFrozen) "Unfreeze" else "Freeze"
                setOnClickListener { confirmFreeze(e) }
            }

            listContainer.addView(row)
        }
    }

    private fun confirmKill(e: KernelManagerUtils.ProcessEntry) {
        AlertDialog.Builder(this)
            .setTitle("Kill Process")
            .setMessage("Force-stopping \"${e.processName}\" may cause instability. Proceed?")
            .setPositiveButton(android.R.string.yes) { _, _ ->
                KernelManagerUtils.killProcess(this, e)
                Toast.makeText(this, "Killed: ${e.processName}", Toast.LENGTH_SHORT).show()
                refreshAfterAction()
            }
            .setNegativeButton(android.R.string.no, null)
            .show()
    }

    private fun confirmFreeze(e: KernelManagerUtils.ProcessEntry) {
        val freeze = !e.isFrozen
        AlertDialog.Builder(this)
            .setTitle(if (freeze) "Freeze App" else "Unfreeze App")
            .setMessage(
                if (freeze) {
                    "Disabling \"${e.packageName}\" will prevent it from running until you " +
                        "unfreeze it. Continue?"
                } else {
                    "Enable \"${e.packageName}\" again?"
                }
            )
            .setPositiveButton(android.R.string.yes) { _, _ ->
                bgExecutor.execute {
                    val ok = if (freeze) {
                        KernelManagerUtils.freezePackage(this, e.packageName)
                    } else {
                        KernelManagerUtils.unfreezePackage(this, e.packageName)
                    }
                    val msg = when {
                        ok && freeze -> "Frozen: ${e.packageName}"
                        ok -> "Unfrozen: ${e.packageName}"
                        freeze -> "Freeze failed (system app?)"
                        else -> "Unfreeze failed (system app?)"
                    }
                    postToUi { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                    refreshAfterAction()
                }
            }
            .setNegativeButton(android.R.string.no, null)
            .show()
    }

    private fun refreshAfterAction() {
        uiHandler.postDelayed({
            bgExecutor.execute {
                val updated = refreshEntries()
                keepPreviousRam(updated)
                lastEntries = updated
                postToUi { renderProcesses(updated) }
            }
        }, 400)
    }

    private companion object {
        const val FAST_TICK_MS = 1_500L
        const val RAM_TICK_COUNT = 4
        const val MAX_ROWS = 50
    }
}
