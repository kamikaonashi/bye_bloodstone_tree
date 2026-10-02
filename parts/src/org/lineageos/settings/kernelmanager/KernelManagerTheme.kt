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

import android.graphics.Color

/**
 * Flashback dashboard themes. Cosmetic only: cards, pills, and graphs on
 * the main Kernel Manager screen. Detail screens and the gaming overlay keep
 * the Modern/M3 look regardless of this setting.
 *
 * Retro Android eras used one dominant accent color across their whole UI,
 * so each flashback theme collapses the dashboard's usual per-metric rainbow
 * down to one or two consistent accent colors.
 */
enum class KernelManagerTheme(
    val label: String,
    val backgroundColor: Int,
    val cardColor: Int,
    val cardCornerRadiusDp: Float,
    /** Real Android elevation, only Material Classic uses it. */
    val cardElevationDp: Float,
    /** Gingerbread predates shadows and used a visible border instead, 0 means none. */
    val cardBorderColor: Int,
    val cardBorderWidthDp: Float,
    val primaryAccent: Int,
    /** Second accent for themes with a genuine two-tone identity. */
    val secondaryAccent: Int,
    val primaryTextColor: Int,
    val secondaryTextColor: Int
) {
    /** Current Material 3 Expressive look, no override is applied at all. */
    MODERN("Modern", 0, 0, 20f, 0f, 0, 0f, 0, 0, Color.WHITE, Color.WHITE),

    /** Ice Cream Sandwich / Jelly Bean: Holo Blue on black, square corners. */
    HOLO(
        "Holo (2011)", Color.BLACK, Color.parseColor("#1A1A1A"), 0f, 0f, 0, 0f,
        Color.parseColor("#33B5E5"), Color.parseColor("#FF8800"),
        Color.WHITE, Color.parseColor("#AAAAAA")
    ),

    /** Lollipop: white paper cards with drop shadows, Material Blue + Teal. */
    MATERIAL_CLASSIC(
        "Material Classic (2014)", Color.parseColor("#FAFAFA"), Color.WHITE, 4f, 2f, 0, 0f,
        Color.parseColor("#2196F3"), Color.parseColor("#009688"),
        Color.parseColor("#212121"), Color.parseColor("#757575")
    ),

    /** Gingerbread: pitch black with thin grey borders, Android Green accent. */
    GINGERBREAD(
        "Gingerbread (2010)", Color.BLACK, Color.parseColor("#131313"), 0f, 0f,
        Color.parseColor("#4D4D4D"), 1f,
        Color.parseColor("#A4C639"), Color.parseColor("#A4C639"),
        Color.WHITE, Color.parseColor("#AAAAAA")
    );

    val isFlashback: Boolean get() = this != MODERN

    companion object {
        /** Converts an int color to a "#RRGGBB" string, as LiveGraphView takes hex. */
        fun toHex(colorInt: Int): String = String.format("#%06X", 0xFFFFFF and colorInt)

        fun fromPrefsValue(value: String?): KernelManagerTheme =
            entries.firstOrNull { it.name == value } ?: MODERN
    }
}
