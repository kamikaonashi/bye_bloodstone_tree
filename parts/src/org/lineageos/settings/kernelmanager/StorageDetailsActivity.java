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

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

import java.util.List;

public final class StorageDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS              = 1_000L;
    private static final int  PARTITION_TICK_COUNT = 10;
    private static final long GRAPH_MAX_KBPS       = 500_000L;
    private static final long SECTOR_SIZE_BYTES    = 512L;

    private LiveGraphView mReadGraph;
    private LiveGraphView mWriteGraph;
    private TextView      mTxtReadSpeed;
    private TextView      mTxtWriteSpeed;
    private TextView      mTxtScheduler;
    private TextView      mTxtTotalRead;
    private TextView      mTxtTotalWritten;
    private LinearLayout  mPartitionContainer;

    private int mPartitionTick = PARTITION_TICK_COUNT;

    private long mLastDiskReadSectors  = -1;
    private long mLastDiskWriteSectors = -1;
    private long mLastDiskTime         = -1;

    @Override protected int getLayoutRes() { return R.layout.activity_storage_details; }

    @Override
    protected void onViewsReady(View root) {
        mReadGraph          = root.findViewById(R.id.storage_read_graph);
        mWriteGraph         = root.findViewById(R.id.storage_write_graph);
        mTxtReadSpeed       = root.findViewById(R.id.txt_read_speed);
        mTxtWriteSpeed      = root.findViewById(R.id.txt_write_speed);
        mTxtScheduler       = root.findViewById(R.id.txt_io_scheduler_current);
        mTxtTotalRead       = root.findViewById(R.id.txt_total_read);
        mTxtTotalWritten    = root.findViewById(R.id.txt_total_written);
        mPartitionContainer = root.findViewById(R.id.partition_list_container);

        if (mReadGraph != null) {
            mReadGraph.setMaxScale(GRAPH_MAX_KBPS);
            mReadGraph.setGraphColor("#00E676");
            mReadGraph.setUnit("MB/s");
            mReadGraph.setShowLabel(false);
        }
        if (mWriteGraph != null) {
            mWriteGraph.setMaxScale(GRAPH_MAX_KBPS);
            mWriteGraph.setGraphColor("#FF9100");
            mWriteGraph.setUnit("MB/s");
            mWriteGraph.setShowLabel(false);
        }

        sBgExecutor.execute(() -> {
            float[] read  = KernelManagerUtils.getStorageReadCache();
            float[] write = KernelManagerUtils.getStorageWriteCache();
            postToUi(() -> {
                if (mReadGraph  != null && read.length  > 0) mReadGraph.setDataPoints(read);
                if (mWriteGraph != null && write.length > 0) mWriteGraph.setDataPoints(write);
            });
        });
    }

    @Override
    protected void onBackgroundTick() {
        // sectors[0]/sectors[1] are raw cumulative counters since boot —
        // used below both for the rate calculation (via delta) and directly
        // for the "Since Boot" lifetime totals.
        long[] sectors = KernelManagerUtils.getRawDiskSectors();
        long readKbps = 0, writeKbps = 0;
        if (sectors[0] >= 0) {
            long now = System.currentTimeMillis();
            if (mLastDiskTime > 0 && now > mLastDiskTime) {
                double secs     = (now - mLastDiskTime) / 1000.0;
                long readDelta  = Math.max(sectors[0] - mLastDiskReadSectors,  0);
                long writeDelta = Math.max(sectors[1] - mLastDiskWriteSectors, 0);
                readKbps  = (long) (readDelta  / 2.0 / secs);
                writeKbps = (long) (writeDelta / 2.0 / secs);
            }
            mLastDiskReadSectors  = sectors[0];
            mLastDiskWriteSectors = sectors[1];
            mLastDiskTime = now;
        }

        final long finalReadKbps  = readKbps;
        final long finalWriteKbps = writeKbps;

        // Total bytes since boot = sectors × 512
        final long totalReadBytes    = sectors[0] >= 0 ? sectors[0] * SECTOR_SIZE_BYTES : 0;
        final long totalWrittenBytes = sectors[1] >= 0 ? sectors[1] * SECTOR_SIZE_BYTES : 0;

        String scheduler = KernelManagerUtils.getCurrentIoScheduler();

        mPartitionTick++;
        List<KernelManagerUtils.PartitionInfo> partitions = null;
        if (mPartitionTick >= PARTITION_TICK_COUNT) {
            partitions     = KernelManagerUtils.getPartitionInfo();
            mPartitionTick = 0;
        }
        final List<KernelManagerUtils.PartitionInfo> finalPartitions = partitions;

        KernelManagerUtils.updateStorageCache(finalReadKbps, finalWriteKbps);

        postToUi(() -> {
            if (mReadGraph  != null) mReadGraph.updateValue(finalReadKbps);
            if (mWriteGraph != null) mWriteGraph.updateValue(finalWriteKbps);

            if (mTxtReadSpeed  != null) mTxtReadSpeed.setText(formatSpeed("Read",  finalReadKbps));
            if (mTxtWriteSpeed != null) mTxtWriteSpeed.setText(formatSpeed("Write", finalWriteKbps));
            if (mTxtScheduler  != null)
                mTxtScheduler.setText("I/O Scheduler: " + scheduler.toUpperCase());

            if (mTxtTotalRead    != null) mTxtTotalRead.setText("Total read: " + formatBytes(totalReadBytes));
            if (mTxtTotalWritten != null) mTxtTotalWritten.setText("Total written: " + formatBytes(totalWrittenBytes));

            if (finalPartitions != null) renderPartitions(finalPartitions);
        });

        scheduleNextTick(TICK_MS);
    }

    private void renderPartitions(List<KernelManagerUtils.PartitionInfo> partitions) {
        if (mPartitionContainer == null) return;
        mPartitionContainer.removeAllViews();

        for (KernelManagerUtils.PartitionInfo p : partitions) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_partition_row, mPartitionContainer, false);

            TextView    tvLabel = row.findViewById(R.id.partition_label);
            TextView    tvUsage = row.findViewById(R.id.partition_usage_text);
            ProgressBar bar     = row.findViewById(R.id.partition_progress);

            if (tvLabel != null)
                tvLabel.setText(String.format("%s  (%s)", p.label, p.mountPath));

            if (tvUsage != null) {
                tvUsage.setText(String.format("%s / %s  (%d%%)",
                        formatMb(p.usedMb), formatMb(p.totalMb), p.usedPercent));
                tvUsage.setTextColor(getColor(
                        p.usedPercent >= 90 ? android.R.color.holo_red_light
                        : p.usedPercent >= 75 ? android.R.color.holo_orange_light
                        : android.R.color.darker_gray));
            }

            if (bar != null) {
                bar.setMax(100);
                bar.setProgress(p.usedPercent);
                int tint = p.usedPercent >= 90 ? Color.parseColor("#FF5252")
                         : p.usedPercent >= 75 ? Color.parseColor("#FF9100")
                                               : Color.parseColor("#00E676");
                bar.getProgressDrawable().setTint(tint);
            }

            mPartitionContainer.addView(row);
        }
    }

    private static String formatSpeed(String prefix, long kbps) {
        if (kbps >= 1024) return String.format("%s: %.1f MB/s", prefix, kbps / 1024.0);
        return String.format("%s: %d KB/s", prefix, kbps);
    }

    private static String formatMb(long mb) {
        if (mb >= 1024) return String.format("%.1f GB", mb / 1024.0);
        return mb + " MB";
    }

    /**
     * Formats a byte count across the full KB→MB→GB→TB range, picking
     * whichever tier keeps the number readable (roughly 1–1024 in that unit).
     * Previously only handled MB/GB, so anything under 1 MB — e.g. shortly
     * after a fresh boot — displayed as a misleading "0 MB".
     */
    private static String formatBytes(long bytes) {
        double kb = bytes / 1024.0;
        double mb = kb / 1024.0;
        double gb = mb / 1024.0;
        double tb = gb / 1024.0;

        if (tb >= 1.0) return String.format("%.2f TB", tb);
        if (gb >= 1.0) return String.format("%.2f GB", gb);
        if (mb >= 1.0) return String.format("%.1f MB", mb);
        if (kb >= 1.0) return String.format("%.0f KB", kb);
        return bytes + " B";
    }
}
