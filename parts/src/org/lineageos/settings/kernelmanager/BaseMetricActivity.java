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

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import androidx.annotation.LayoutRes;
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Base class for all Kernel Manager detail screens.
 *
 * The polling contract:
 *   1. onResume() posts the first tick to the background executor.
 *   2. onBackgroundTick() runs on the background thread — do all I/O here.
 *   3. Call postToUi(Runnable) inside onBackgroundTick() to push results to the UI thread.
 *   4. At the end of onBackgroundTick(), call scheduleNextTick(delayMs) to keep polling.
 *      If you don't call it, polling stops (useful for static screens).
 *   5. onPause() cancels any pending tick so we don't poll while off-screen.
 */
public abstract class BaseMetricActivity extends CollapsingToolbarBaseActivity {

    /** Single-thread executor shared across all subclasses. Kept alive for the process lifetime. */
    protected static final Executor sBgExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "KernelManager-bg");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    protected final Handler mUiHandler = new Handler(Looper.getMainLooper());

    // Single Runnable instance — must be the same object so removeCallbacks() works.
    private final Runnable mTickDispatch = () -> sBgExecutor.execute(this::onBackgroundTick);

    private volatile boolean mIsActive = false;

    // -------------------------------------------------------------------------
    // Subclass contract
    // -------------------------------------------------------------------------

    /** Return the layout resource to inflate. */
    @LayoutRes
    protected abstract int getLayoutRes();

    /**
     * Called once after inflation. All views are accessible. Runs on the UI thread.
     * Do NOT do I/O here.
     */
    protected abstract void onViewsReady(View root);

    /**
     * Called on the background thread every polling interval.
     * Do all sysfs / procfs reads here, then use postToUi() to update views.
     * Call scheduleNextTick(delayMs) at the end to continue polling.
     */
    protected abstract void onBackgroundTick();

    // -------------------------------------------------------------------------
    // Helpers for subclasses
    // -------------------------------------------------------------------------

    /** Post a UI update. Safe to call from onBackgroundTick(). */
    protected final void postToUi(Runnable r) {
        mUiHandler.post(r);
    }

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        View root = LayoutInflater.from(this).inflate(getLayoutRes(), null);
        setContentView(root);
        onViewsReady(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mIsActive = true;
        mUiHandler.post(mTickDispatch); // kick first tick immediately
    }

    @Override
    protected void onPause() {
        super.onPause();
        mIsActive = false;
        mUiHandler.removeCallbacks(mTickDispatch);
    }

    protected final void scheduleNextTick(long delayMs) {
        // Only reschedule if the activity is actively on screen
        if (mIsActive) {
            mUiHandler.postDelayed(mTickDispatch, delayMs);
        }
    }
}
