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

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One set of sound settings, the Kotlin side of darkmoon::Params. [toBytes] writes the exact 72
 * byte little endian layout the native engine expects, the flags are derived from the values.
 */
class SoundProfile(
    var preampDb: Float = 0f,
    val eqDb: FloatArray = FloatArray(BANDS),
    var bass: Float = 0f,
    var clarity: Float = 0f,
    var width: Float = 1f,
    var crossfeed: Float = 0f,
    var compressor: Float = 0f,
    var ceilingDb: Float = -1f
) {
    fun copy() = SoundProfile(
        preampDb, eqDb.copyOf(), bass, clarity, width, crossfeed, compressor, ceilingDb
    )

    fun toBytes(): ByteArray {
        var flags = FLAG_LIMITER
        if (eqDb.any { it != 0f }) flags = flags or FLAG_EQ
        if (bass > 0f) flags = flags or FLAG_BASS
        if (clarity > 0f) flags = flags or FLAG_CLARITY
        if (width != 1f) flags = flags or FLAG_WIDTH
        if (crossfeed > 0f) flags = flags or FLAG_CROSSFEED
        if (compressor > 0f) flags = flags or FLAG_COMPRESSOR

        return ByteBuffer.allocate(SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(flags)
            putFloat(preampDb)
            eqDb.forEach { putFloat(it) }
            putFloat(bass)
            putFloat(clarity)
            putFloat(width)
            putFloat(crossfeed)
            putFloat(compressor)
            putFloat(ceilingDb)
        }.array()
    }

    fun toJson(): String = JSONObject().apply {
        put("preamp", preampDb.toDouble())
        put("eq", org.json.JSONArray(eqDb.map { it.toDouble() }))
        put("bass", bass.toDouble())
        put("clarity", clarity.toDouble())
        put("width", width.toDouble())
        put("crossfeed", crossfeed.toDouble())
        put("comp", compressor.toDouble())
        put("ceiling", ceilingDb.toDouble())
    }.toString()

    companion object {
        const val BANDS = 10
        const val SIZE = 72

        private const val FLAG_EQ = 1 shl 0
        private const val FLAG_BASS = 1 shl 1
        private const val FLAG_CLARITY = 1 shl 2
        private const val FLAG_WIDTH = 1 shl 3
        private const val FLAG_CROSSFEED = 1 shl 4
        private const val FLAG_COMPRESSOR = 1 shl 5
        private const val FLAG_LIMITER = 1 shl 6

        val BAND_LABELS =
            listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")

        fun fromJson(json: String?): SoundProfile? = try {
            val o = JSONObject(json ?: return null)
            val eq = o.getJSONArray("eq")
            SoundProfile(
                o.getDouble("preamp").toFloat(),
                FloatArray(BANDS) { eq.getDouble(it).toFloat() },
                o.getDouble("bass").toFloat(),
                o.getDouble("clarity").toFloat(),
                o.getDouble("width").toFloat(),
                o.getDouble("crossfeed").toFloat(),
                o.getDouble("comp").toFloat(),
                o.getDouble("ceiling").toFloat()
            )
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Starting points for a profile. They differ between speaker and headphones: the speaker gets
 * more width and no crossfeed, headphones get crossfeed so hard panned sound is less fatiguing.
 */
enum class SoundPreset(val id: String, val label: String) {
    FLAT("flat", "Flat"),
    MUSIC("music", "Music"),
    MOVIE("movie", "Movie"),
    GAME("game", "Game"),
    VOICE("voice", "Voice"),
    BASS("bass", "Bass boost"),
    CUSTOM("custom", "Custom");

    fun build(headphones: Boolean): SoundProfile {
        fun p(
            eq: FloatArray, bass: Float, clarity: Float, width: Float, cross: Float, comp: Float
        ) = SoundProfile(
            eqDb = eq, bass = bass, clarity = clarity,
            width = if (headphones) 1f + (width - 1f) * 0.5f else width,
            crossfeed = if (headphones) cross else 0f, compressor = comp
        )
        return when (this) {
            FLAT, CUSTOM -> SoundProfile()
            MUSIC -> p(floatArrayOf(2.5f, 2f, 1f, 0f, -0.5f, 0f, 0.5f, 1.5f, 2.5f, 2f), 0.25f, 0.25f, 1.15f, 0.30f, 0.20f)
            MOVIE -> p(floatArrayOf(4f, 3f, 1.5f, 0f, -1f, 0f, 1.5f, 2f, 2f, 1f), 0.40f, 0.30f, 1.40f, 0.45f, 0.50f)
            GAME -> p(floatArrayOf(1f, 0f, 0f, -1f, 0f, 1f, 3f, 4f, 3f, 1f), 0.20f, 0.50f, 1.30f, 0.30f, 0.30f)
            VOICE -> p(floatArrayOf(-6f, -4f, -2f, 0f, 2f, 4f, 4f, 2f, 0f, -2f), 0f, 0.30f, 1f, 0f, 0.50f)
            BASS -> p(floatArrayOf(6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f, 0f), 0.80f, 0.10f, 1f, 0.20f, 0.20f)
        }
    }

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: FLAT
    }
}
