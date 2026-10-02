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
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.android.settingslib.widget.SliderPreference
import org.lineageos.settings.R

class SoundSettingsFragment : SettingsBasePreferenceFragment() {
    private lateinit var enabled: SwitchPreferenceCompat
    private lateinit var profile: ListPreference
    private lateinit var preset: ListPreference
    private lateinit var sliders: Map<String, SliderPreference>
    private lateinit var equalizer: Preference

    /** The slot being edited, which is not always the one currently playing. */
    private var slot = SoundPrefs.SPEAKER

    private val labels = mapOf(
        KEY_PREAMP to "Preamp", KEY_BASS to "Bass", KEY_CLARITY to "Clarity",
        KEY_COMPRESSOR to "Loudness", KEY_WIDTH to "Stereo width", KEY_CROSSFEED to "Crossfeed"
    )

    private fun format(key: String, value: Int) =
        if (key == KEY_PREAMP) String.format("%+d dB", value) else "$value%"

    /**
     * Sets a slider and shows its value next to the name. The percent sliders step by 5 and the
     * slider widget throws if handed anything else, but a profile can hold odd values (headphone
     * presets halve the stereo width, 1.15 becomes 107), so snap to the step for display only.
     */
    private fun show(key: String, value: Int) {
        val slider = sliders[key]!!
        val shown = if (key == KEY_PREAMP) value else Math.round(value / 5f) * 5
        slider.value = shown
        slider.title = "${labels[key]}  ·  ${format(key, shown)}"
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.sound_settings, rootKey)

        enabled = findPreference(KEY_ENABLED)!!
        profile = findPreference(KEY_PROFILE)!!
        preset = findPreference(KEY_PRESET)!!
        equalizer = findPreference(KEY_EQUALIZER)!!
        sliders = listOf(KEY_PREAMP, KEY_BASS, KEY_CLARITY, KEY_COMPRESSOR, KEY_WIDTH, KEY_CROSSFEED)
            .associateWith { findPreference<SliderPreference>(it)!! }

        slot = SoundEngine.activeSlot() ?: SoundPrefs.SPEAKER

        enabled.isChecked = SoundPrefs.isEnabled(requireContext())
        enabled.setOnPreferenceChangeListener { _, value ->
            SoundEngine.setEnabled(requireContext(), value as Boolean)
            true
        }

        profile.entries = arrayOf("Speaker", "Headphones")
        profile.entryValues = arrayOf("0", "1")
        profile.setOnPreferenceChangeListener { _, value ->
            slot = (value as String).toInt()
            bind()
            true
        }

        preset.entries = SoundPreset.entries.filter { it != SoundPreset.CUSTOM }
            .map { it.label }.toTypedArray()
        preset.entryValues = SoundPreset.entries.filter { it != SoundPreset.CUSTOM }
            .map { it.id }.toTypedArray()
        preset.setOnPreferenceChangeListener { _, value ->
            SoundPrefs.setPreset(requireContext(), slot, SoundPreset.fromId(value as String))
            SoundEngine.push(requireContext())
            bind()
            true
        }

        sliders[KEY_PREAMP]!!.setLabelFormater { String.format("%+d dB", it.toInt()) }
        sliders[KEY_WIDTH]!!.setLabelFormater { "${it.toInt()}%" }
        listOf(KEY_BASS, KEY_CLARITY, KEY_COMPRESSOR, KEY_CROSSFEED).forEach {
            sliders[it]!!.setLabelFormater { v -> "${v.toInt()}%" }
        }
        sliders.forEach { (key, slider) ->
            slider.setOnPreferenceChangeListener { _, value ->
                slider.title = "${labels[key]}  ·  ${format(key, value as Int)}"
                edit(key, value)
                true
            }
        }

        equalizer.setOnPreferenceClickListener {
            startActivity(
                android.content.Intent(requireContext(), EqualizerActivity::class.java)
                    .putExtra(EqualizerFragment.EXTRA_SLOT, slot)
            )
            true
        }
    }

    override fun onResume() {
        super.onResume()
        bind()
    }

    /** Shows the saved values of the slot being edited. */
    private fun bind() {
        val ctx = requireContext()
        val p = SoundPrefs.getProfile(ctx, slot)
        val playing = SoundEngine.activeSlot()

        profile.value = slot.toString()
        profile.summary = when {
            playing == null -> if (slot == 0) "Speaker" else "Headphones"
            playing == slot -> (if (slot == 0) "Speaker" else "Headphones") + " · playing now"
            else -> (if (slot == 0) "Speaker" else "Headphones") + " · not the current output"
        }

        val current = SoundPrefs.getPreset(ctx, slot)
        preset.value = if (current == SoundPreset.CUSTOM) null else current.id
        preset.summary = current.label

        show(KEY_PREAMP, p.preampDb.toInt())
        show(KEY_BASS, (p.bass * 100).toInt())
        show(KEY_CLARITY, (p.clarity * 100).toInt())
        show(KEY_COMPRESSOR, (p.compressor * 100).toInt())
        show(KEY_WIDTH, (p.width * 100).toInt())
        show(KEY_CROSSFEED, (p.crossfeed * 100).toInt())
        sliders[KEY_CROSSFEED]!!.isEnabled = slot == SoundPrefs.HEADPHONES

        val eqChanged = p.eqDb.any { it != 0f }
        equalizer.summary = if (eqChanged) "Adjusted" else "Flat"
    }

    private fun edit(key: String, value: Int) {
        val ctx = requireContext()
        val p = SoundPrefs.getProfile(ctx, slot).copy()
        when (key) {
            KEY_PREAMP -> p.preampDb = value.toFloat()
            KEY_BASS -> p.bass = value / 100f
            KEY_CLARITY -> p.clarity = value / 100f
            KEY_COMPRESSOR -> p.compressor = value / 100f
            KEY_WIDTH -> p.width = value / 100f
            KEY_CROSSFEED -> p.crossfeed = value / 100f
        }
        SoundPrefs.setCustom(ctx, slot, p)
        SoundEngine.push(ctx)
        preset.value = null
        preset.summary = SoundPreset.CUSTOM.label
    }

    private companion object {
        const val KEY_ENABLED = "sound_enabled"
        const val KEY_PROFILE = "sound_profile"
        const val KEY_PRESET = "sound_preset"
        const val KEY_EQUALIZER = "sound_equalizer"
        const val KEY_PREAMP = "sound_preamp"
        const val KEY_BASS = "sound_bass"
        const val KEY_CLARITY = "sound_clarity"
        const val KEY_COMPRESSOR = "sound_compressor"
        const val KEY_WIDTH = "sound_width"
        const val KEY_CROSSFEED = "sound_crossfeed"
    }
}
