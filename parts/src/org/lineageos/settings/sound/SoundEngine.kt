/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.sound

import android.content.Context
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Owns the native sound engine, which lives on the music output mix as a global (session 0)
 * effect. The effect exists as long as this process holds it, so the app runs persistent. The
 * profiles are sent to the engine, which picks speaker or headphones from the output device.
 */
object SoundEngine {
    private const val TAG = "DarkmoonSound"

    private const val PARAM_PROFILE_SPEAKER = 0
    private const val PARAM_ACTIVE_PROFILE = 2

    private val IMPL_UUID = UUID.fromString("485241d2-f9c8-4793-89a0-57ce3bbfbda9")

    private const val RETRY_MS = 3_000L
    private const val MAX_RETRIES = 40
    private const val WATCHDOG_MS = 10_000L

    private class DarkmoonEffect : AudioEffect(EFFECT_TYPE_NULL, IMPL_UUID, 0, 0)

    private val handler = Handler(Looper.getMainLooper())
    private var effect: DarkmoonEffect? = null
    private var watching = false

    private fun key(value: Int) =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    /** Connects the engine if the user turned it on. Safe to call again. */
    @Synchronized
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (!SoundPrefs.isEnabled(app)) return
        connect(app, 0)
        startWatchdog(app)
    }

    /**
     * The effect handle dies with the audio server, which restarts now and then. Check on it
     * and connect again so the engine does not stay silently off until the next reboot.
     */
    private fun startWatchdog(app: Context) {
        if (watching) return
        watching = true
        handler.postDelayed(object : Runnable {
            override fun run() {
                synchronized(this@SoundEngine) {
                    if (!SoundPrefs.isEnabled(app)) {
                        watching = false
                        return
                    }
                    if (effect != null && activeSlot() == null) {
                        Log.w(TAG, "Audio server restarted, reconnecting")
                        try {
                            effect?.release()
                        } catch (t: Throwable) {
                        }
                        effect = null
                    }
                    if (effect == null) connect(app, 0)
                }
                handler.postDelayed(this, WATCHDOG_MS)
            }
        }, WATCHDOG_MS)
    }

    @Synchronized
    private fun connect(app: Context, attempt: Int) {
        if (effect != null) {
            push(app)
            return
        }
        try {
            val e = DarkmoonEffect()
            effect = e
            push(app)
            Log.i(TAG, "Darkmoon SoundEngine connected")
        } catch (t: Throwable) {
            // The audio server may not be ready this early in boot.
            effect = null
            if (attempt < MAX_RETRIES) {
                handler.postDelayed({ connect(app, attempt + 1) }, RETRY_MS)
            } else {
                Log.e(TAG, "Could not create the Darkmoon SoundEngine", t)
            }
        }
    }

    /** Sends both profiles and switches the effect on or off to match the master switch. */
    @Synchronized
    fun push(ctx: Context) {
        val app = ctx.applicationContext
        val e = effect ?: return
        try {
            for (slot in intArrayOf(SoundPrefs.SPEAKER, SoundPrefs.HEADPHONES)) {
                val status = e.setParameter(
                    key(PARAM_PROFILE_SPEAKER + slot), SoundPrefs.getProfile(app, slot).toBytes()
                )
                if (status != AudioEffect.SUCCESS) Log.w(TAG, "Profile $slot rejected: $status")
            }
            e.setEnabled(SoundPrefs.isEnabled(app))
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to push the profiles", t)
        }
    }

    /** Turns the engine on or off, connecting or releasing the effect as needed. */
    @Synchronized
    fun setEnabled(ctx: Context, enabled: Boolean) {
        val app = ctx.applicationContext
        SoundPrefs.setEnabled(app, enabled)
        if (enabled) {
            connect(app, 0)
            startWatchdog(app)
        } else {
            handler.removeCallbacksAndMessages(null)
            watching = false
            try {
                effect?.setEnabled(false)
                effect?.release()
            } catch (t: Throwable) {
                Log.w(TAG, "Release failed", t)
            }
            effect = null
        }
    }

    /** Which profile the output device currently uses, null when the engine is not connected. */
    @Synchronized
    fun activeSlot(): Int? {
        val e = effect ?: return null
        return try {
            val value = ByteArray(4)
            if (e.getParameter(key(PARAM_ACTIVE_PROFILE), value) == 4) {
                ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN).int
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
    }
}
