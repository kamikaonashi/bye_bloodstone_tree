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
import android.content.SharedPreferences

/** Saved choices: the master switch and, per profile slot, the preset and the custom values. */
object SoundPrefs {
    const val SPEAKER = 0
    const val HEADPHONES = 1

    private const val PREFS = "sound_prefs"
    private const val KEY_ENABLED = "enabled"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getPreset(ctx: Context, slot: Int) =
        SoundPreset.fromId(prefs(ctx).getString("preset_$slot", null))

    fun setPreset(ctx: Context, slot: Int, preset: SoundPreset) {
        prefs(ctx).edit().putString("preset_$slot", preset.id).apply()
    }

    /** The values in use for a slot, from its preset or from what the user dialed in. */
    fun getProfile(ctx: Context, slot: Int): SoundProfile {
        val preset = getPreset(ctx, slot)
        if (preset != SoundPreset.CUSTOM) return preset.build(slot == HEADPHONES)
        return SoundProfile.fromJson(prefs(ctx).getString("custom_$slot", null))
            ?: SoundProfile()
    }

    /** Stores hand made values, which switches the slot to the Custom preset. */
    fun setCustom(ctx: Context, slot: Int, profile: SoundProfile) {
        prefs(ctx).edit()
            .putString("custom_$slot", profile.toJson())
            .putString("preset_$slot", SoundPreset.CUSTOM.id)
            .apply()
    }
}
