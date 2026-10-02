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

import android.os.Bundle
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.SliderPreference
import org.lineageos.settings.R

/** Ten band equalizer for one profile, one slider per band. */
class EqualizerFragment : SettingsBasePreferenceFragment() {
    private val slot get() = requireArguments().getInt(EXTRA_SLOT, SoundPrefs.SPEAKER)
    private var sliders = emptyList<SliderPreference>()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.equalizer_settings, rootKey)

        sliders = (0 until SoundProfile.BANDS).map { band ->
            findPreference<SliderPreference>("eq_$band")!!.also { slider ->
                slider.setLabelFormater { String.format("%+d dB", it.toInt()) }
                slider.setOnPreferenceChangeListener { _, value ->
                    slider.title = title(band, value as Int)
                    val ctx = requireContext()
                    val p = SoundPrefs.getProfile(ctx, slot).copy()
                    p.eqDb[band] = value.toFloat()
                    SoundPrefs.setCustom(ctx, slot, p)
                    SoundEngine.push(ctx)
                    true
                }
            }
        }

        findPreference<androidx.preference.Preference>("eq_reset")!!
            .setOnPreferenceClickListener {
                val ctx = requireContext()
                val p = SoundPrefs.getProfile(ctx, slot).copy()
                p.eqDb.fill(0f)
                SoundPrefs.setCustom(ctx, slot, p)
                SoundEngine.push(ctx)
                bind()
                true
            }
    }

    override fun onResume() {
        super.onResume()
        bind()
    }

    private fun bind() {
        val p = SoundPrefs.getProfile(requireContext(), slot)
        sliders.forEachIndexed { band, slider ->
            slider.value = p.eqDb[band].toInt()
            slider.title = title(band, p.eqDb[band].toInt())
        }
    }

    private fun title(band: Int, db: Int) =
        String.format("%s  ·  %+d dB", SoundProfile.BAND_LABELS[band], db)

    companion object {
        const val EXTRA_SLOT = "slot"
    }
}
