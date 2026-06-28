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

import android.view.View;
import android.widget.TextView;
import org.lineageos.settings.R;
import org.lineageos.settings.kernelmanager.ui.LiveGraphView;

public final class NetworkDetailsActivity extends BaseMetricActivity {

    private static final long TICK_MS = 1_000L;

    private LiveGraphView mGraph;
    private TextView      mTxtRx, mTxtTx, mTxtPeak;
    private TextView      mTxtTotalDownload, mTxtTotalUpload;

    private long mLastRx, mLastTx, mLastTime;
    private long mPeakKb = 0;

    @Override protected int getLayoutRes() { return R.layout.activity_network_details; }

    @Override
    protected void onViewsReady(View root) {
        mGraph            = root.findViewById(R.id.net_detail_graph);
        mTxtRx            = root.findViewById(R.id.txt_download_speed);
        mTxtTx            = root.findViewById(R.id.txt_upload_speed);
        mTxtPeak          = root.findViewById(R.id.txt_net_peak);
        mTxtTotalDownload = root.findViewById(R.id.txt_total_download);
        mTxtTotalUpload   = root.findViewById(R.id.txt_total_upload);

        if (mGraph != null) {
            mGraph.setMaxScale(10_240L);
            mGraph.setGraphColor("#FF9100");
            mGraph.setUnit("MB/s");
            mGraph.setShowLabel(false);
        }

        sBgExecutor.execute(() -> {
            float[] rx = KernelManagerUtils.getNetRxCache();
            float[] tx = KernelManagerUtils.getNetTxCache();
            int len = Math.min(rx.length, tx.length);
            float[] combined = new float[len];
            for (int i = 0; i < len; i++) combined[i] = rx[i] + tx[i];
            postToUi(() -> {
                if (mGraph != null && combined.length > 0) mGraph.setDataPoints(combined);
            });
        });
    }

    @Override
    protected void onBackgroundTick() {
        // stats[0]/stats[1] are raw cumulative rx/tx bytes since boot — used
        // both for the rate calculation (via delta) and directly below for
        // the "Since Boot" lifetime totals.
        long[]  stats = KernelManagerUtils.getNetworkTrafficBytes();
        long    now   = System.currentTimeMillis();
        double  secs  = (mLastTime > 0 && now > mLastTime) ? (now - mLastTime) / 1000.0 : 1.0;

        final double rx, tx;
        if (mLastTime > 0) {
            rx = Math.max(stats[0] - mLastRx, 0) / secs / 1024.0;
            tx = Math.max(stats[1] - mLastTx, 0) / secs / 1024.0;
        } else {
            rx = 0; tx = 0;
        }
        long combined = (long)(rx + tx);
        if (combined > mPeakKb) mPeakKb = combined;

        mLastRx   = stats[0];
        mLastTx   = stats[1];
        mLastTime = now;

        final long peak = mPeakKb;
        final long totalRxBytes = stats[0];
        final long totalTxBytes = stats[1];

        postToUi(() -> {
            if (mGraph   != null) mGraph.updateValue(combined);
            if (mTxtRx   != null) mTxtRx.setText(formatKb("↓", rx));
            if (mTxtTx   != null) mTxtTx.setText(formatKb("↑", tx));
            if (mTxtPeak != null) mTxtPeak.setText("Peak: " + formatKbShort(peak));

            if (mTxtTotalDownload != null)
                mTxtTotalDownload.setText("Total downloaded: " + formatBytes(totalRxBytes));
            if (mTxtTotalUpload != null)
                mTxtTotalUpload.setText("Total uploaded: " + formatBytes(totalTxBytes));
        });

        scheduleNextTick(TICK_MS);
    }

    private static String formatKb(String dir, double kb) {
        return kb >= 1024
                ? String.format("%s %.2f MB/s", dir, kb / 1024.0)
                : String.format("%s %.1f KB/s", dir, kb);
    }

    private static String formatKbShort(long kb) {
        return kb >= 1024
                ? String.format("%.1f MB/s", kb / 1024.0)
                : kb + " KB/s";
    }

    /**
     * Formats a byte count across the full KB→MB→GB→TB range — see
     * StorageDetailsActivity.formatBytes() for why the MB/GB-only version
     * was insufficient right after a fresh boot.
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
