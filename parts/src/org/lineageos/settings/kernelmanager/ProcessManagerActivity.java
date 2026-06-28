/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.lineageos.settings.R;

import java.util.HashMap;
import java.util.List;

public final class ProcessManagerActivity extends BaseMetricActivity {

    private static final long FAST_TICK_MS   = 1_500L;
    private static final int  RAM_TICK_COUNT = 4;

    private LinearLayout mHeaderRow;
    private LinearLayout mListContainer;

    private List<KernelManagerUtils.ProcessEntry> mLastEntries = null;
    private long mLastTickTime   = 0;
    private int  mRamTickCounter = RAM_TICK_COUNT;

    @Override protected int getLayoutRes() { return R.layout.activity_process_manager; }

    @Override
    protected void onViewsReady(View root) {
        mHeaderRow     = root.findViewById(R.id.process_header_row);
        mListContainer = root.findViewById(R.id.process_list_container);
        buildHeaderRow();
    }

    @Override
    protected void onBackgroundTick() {
        long now     = System.currentTimeMillis();
        double elapsed = (mLastTickTime > 0) ? (now - mLastTickTime) / 1000.0 : 1.0;
        mLastTickTime  = now;

        List<KernelManagerUtils.ProcessEntry> entries =
                KernelManagerUtils.getTaskManagerEntries(this, elapsed);

        mRamTickCounter++;
        if (mRamTickCounter >= RAM_TICK_COUNT) {
            KernelManagerUtils.enrichWithMemory(this, entries);
            mRamTickCounter = 0;
        } else if (mLastEntries != null) {
            HashMap<Integer, Double> ramCache = new HashMap<>();
            for (KernelManagerUtils.ProcessEntry prev : mLastEntries) {
                ramCache.put(prev.pid, prev.ramMb);
            }
            for (KernelManagerUtils.ProcessEntry e : entries) {
                Double cached = ramCache.get(e.pid);
                if (cached != null) e.ramMb = cached;
            }
        }

        mLastEntries = entries;
        postToUi(() -> renderProcesses(entries));
        scheduleNextTick(FAST_TICK_MS);
    }

    private void buildHeaderRow() {
        if (mHeaderRow == null) return;
        mHeaderRow.removeAllViews();
        addHeaderCell(mHeaderRow, "Process", 0,            1.8f);
        addHeaderCell(mHeaderRow, "RAM",     Gravity.END,  0.65f);
        addHeaderCell(mHeaderRow, "Net ↕",  Gravity.END,  0.75f);
        addHeaderCell(mHeaderRow, "",        Gravity.END,  0.6f);
        addHeaderCell(mHeaderRow, "",        Gravity.END,  0.75f);
    }

    private void addHeaderCell(LinearLayout parent, String text, int gravity, float weight) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(getColor(android.R.color.darker_gray));
        tv.setGravity(gravity == 0 ? Gravity.START : gravity);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        tv.setLayoutParams(lp);
        parent.addView(tv);
    }

    private void renderProcesses(List<KernelManagerUtils.ProcessEntry> entries) {
        if (mListContainer == null) return;
        mListContainer.removeAllViews();

        int count = 0;
        for (KernelManagerUtils.ProcessEntry e : entries) {
            if (count++ >= 50) break;

            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_task_row, mListContainer, false);

            TextView tvName = row.findViewById(R.id.task_proc_name);
            if (tvName != null) {
                String display = e.processName;
                int lastDot = display.lastIndexOf('.');
                if (lastDot > 0 && lastDot < display.length() - 1)
                    display = display.substring(lastDot + 1);
                tvName.setText(display);
                tvName.setAlpha(e.isFrozen ? 0.45f : 1.0f);
            }

            TextView tvRam = row.findViewById(R.id.task_ram_mb);
            if (tvRam != null) {
                tvRam.setText(e.ramMb > 0
                        ? (e.ramMb >= 1024
                                ? String.format("%.1fG", e.ramMb / 1024.0)
                                : String.format("%.0fM", e.ramMb))
                        : "—");
            }

            TextView tvNet = row.findViewById(R.id.task_net_kb);
            if (tvNet != null) {
                double combined = e.rxKb + e.txKb;
                if (combined >= 0.5) {
                    tvNet.setText(combined >= 1024
                            ? String.format("%.1fM", combined / 1024.0)
                            : String.format("%.0fK", combined));
                    tvNet.setTextColor(getColor(android.R.color.holo_orange_light));
                } else {
                    tvNet.setText("—");
                    tvNet.setTextColor(getColor(android.R.color.darker_gray));
                }
            }

            View btnKill = row.findViewById(R.id.task_btn_kill);
            if (btnKill != null) {
                btnKill.setOnClickListener(v ->
                    new AlertDialog.Builder(this)
                        .setTitle("Kill Process")
                        .setMessage("Force-stopping \"" + e.processName
                                + "\" may cause instability. Proceed?")
                        .setPositiveButton(android.R.string.yes, (d, w) -> {
                            KernelManagerUtils.killProcess(this, e);
                            Toast.makeText(this, "Killed: " + e.processName,
                                    Toast.LENGTH_SHORT).show();
                            refreshAfterAction();
                        })
                        .setNegativeButton(android.R.string.no, null)
                        .show());
            }

            TextView btnFreeze = row.findViewById(R.id.task_btn_freeze);
            if (btnFreeze != null) {
                btnFreeze.setText(e.isFrozen ? "Unfreeze" : "Freeze");
                btnFreeze.setTextColor(getColor(e.isFrozen
                        ? android.R.color.holo_green_light
                        : android.R.color.holo_blue_light));
                btnFreeze.setOnClickListener(v -> {
                    String action = e.isFrozen ? "unfreeze" : "freeze";
                    new AlertDialog.Builder(this)
                        .setTitle(action.equals("freeze") ? "Freeze App" : "Unfreeze App")
                        .setMessage(action.equals("freeze")
                                ? "Disabling \"" + e.packageName
                                        + "\" will prevent it from running until you unfreeze it. Continue?"
                                : "Enable \"" + e.packageName + "\" again?")
                        .setPositiveButton(android.R.string.yes, (d, w) -> {
                            sBgExecutor.execute(() -> {
                                boolean ok;
                                String msg;
                                if (e.isFrozen) {
                                    ok  = KernelManagerUtils.unfreezePackage(this, e.packageName);
                                    msg = ok ? "Unfrozen: " + e.packageName
                                             : "Unfreeze failed (system app?)";
                                } else {
                                    ok  = KernelManagerUtils.freezePackage(this, e.packageName);
                                    msg = ok ? "Frozen: " + e.packageName
                                             : "Freeze failed (system app?)";
                                }
                                final String finalMsg = msg;
                                postToUi(() -> Toast.makeText(this, finalMsg,
                                        Toast.LENGTH_SHORT).show());
                                refreshAfterAction();
                            });
                        })
                        .setNegativeButton(android.R.string.no, null)
                        .show();
                });
            }

            mListContainer.addView(row);
        }
    }

    private void refreshAfterAction() {
        mUiHandler.postDelayed(() ->
            sBgExecutor.execute(() -> {
                long t  = System.currentTimeMillis();
                double el = (mLastTickTime > 0) ? (t - mLastTickTime) / 1000.0 : 1.0;
                mLastTickTime = t;

                List<KernelManagerUtils.ProcessEntry> updated =
                        KernelManagerUtils.getTaskManagerEntries(this, el);

                if (mLastEntries != null) {
                    HashMap<Integer, Double> rc = new HashMap<>();
                    for (KernelManagerUtils.ProcessEntry p : mLastEntries) rc.put(p.pid, p.ramMb);
                    for (KernelManagerUtils.ProcessEntry p : updated) {
                        Double c = rc.get(p.pid);
                        if (c != null) p.ramMb = c;
                    }
                }
                mLastEntries = updated;
                postToUi(() -> renderProcesses(updated));
            }), 400);
    }
}
