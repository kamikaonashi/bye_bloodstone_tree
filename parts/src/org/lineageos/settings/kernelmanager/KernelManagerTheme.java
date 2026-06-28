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

/**
 * Flashback dashboard themes. Cosmetic only — cards, pills, and graphs on
 * the main Kernel Manager screen. Detail screens (CpuDetailsActivity etc.)
 * and the gaming overlay keep the current Modern/M3 look regardless of this
 * setting, which keeps the feature scoped to where the visual payoff is
 * highest rather than touching every screen in the app.
 *
 * Retro Android eras used one dominant accent color across their whole UI
 * rather than per-widget rainbow accents — a Holo app was "black + one
 * blue used everywhere," not six different tones. So each flashback theme
 * here collapses the dashboard's usual per-metric rainbow (green CPU,
 * purple GPU, blue RAM...) down to one or two consistent accent colors,
 * which is both period-accurate and far simpler than recreating six
 * era-appropriate rainbow accents per theme.
 */
public enum KernelManagerTheme {

    /** Current Material 3 Expressive look — dynamic color, large rounded
     *  corners, per-metric rainbow accents. Applying no override at all
     *  when this is selected; the existing static drawables handle it. */
    MODERN,

    /** Ice Cream Sandwich / Jelly Bean, 2011–2013 — Holo Blue on black,
     *  completely square corners, no elevation. */
    HOLO,

    /** Lollipop, 2014 — the original Material Design: white "paper" cards
     *  with real drop shadows, modest 4dp rounding, Material Blue + Teal. */
    MATERIAL_CLASSIC,

    /** Gingerbread, 2010–2011 — pitch black with thin grey borders
     *  (elevation/shadows didn't exist yet, so boxy outlines carried the
     *  whole visual language), Android Green accent. */
    GINGERBREAD;

    public boolean isFlashback() {
        return this != MODERN;
    }

    public int backgroundColor() {
        switch (this) {
            case HOLO:             return Color.BLACK;
            case MATERIAL_CLASSIC: return Color.parseColor("#FAFAFA");
            case GINGERBREAD:      return Color.BLACK;
            default:                return 0; // MODERN — unused, no override applied
        }
    }

    public int cardColor() {
        switch (this) {
            case HOLO:             return Color.parseColor("#1A1A1A");
            case MATERIAL_CLASSIC: return Color.WHITE;
            case GINGERBREAD:      return Color.parseColor("#131313");
            default:                return 0;
        }
    }

    public float cardCornerRadiusDp() {
        switch (this) {
            case HOLO:             return 0f;
            case MATERIAL_CLASSIC: return 4f;  // Material's original modest rounding
            case GINGERBREAD:      return 0f;
            default:                return 20f; // MODERN — unused
        }
    }

    /** Real Android elevation/shadow — only Material Classic uses this;
     *  Holo and Gingerbread both predate elevation as a depth cue. */
    public float cardElevationDp() {
        return this == MATERIAL_CLASSIC ? 2f : 0f;
    }

    /** Gingerbread predates shadows entirely, so it relied on a visible
     *  1px border to separate surfaces instead. Every other theme returns
     *  0 (no border drawn). */
    public int cardBorderColor() {
        return this == GINGERBREAD ? Color.parseColor("#4D4D4D") : 0;
    }

    public float cardBorderWidthDp() {
        return this == GINGERBREAD ? 1f : 0f;
    }

    public int primaryAccent() {
        switch (this) {
            case HOLO:             return Color.parseColor("#33B5E5"); // Holo Blue
            case MATERIAL_CLASSIC: return Color.parseColor("#2196F3"); // Material Blue 500
            case GINGERBREAD:      return Color.parseColor("#A4C639"); // Android Green
            default:                return 0;
        }
    }

    /** Second accent for themes with a genuine two-tone identity
     *  (Material's Blue+Teal pairing). Holo/Gingerbread stay monochrome,
     *  matching how those UIs actually looked. */
    public int secondaryAccent() {
        switch (this) {
            case HOLO:             return Color.parseColor("#FF8800"); // Holo Orange
            case MATERIAL_CLASSIC: return Color.parseColor("#009688"); // Material Teal 500
            case GINGERBREAD:      return Color.parseColor("#A4C639"); // stays monochrome
            default:                return 0;
        }
    }

    public int primaryTextColor() {
        return this == MATERIAL_CLASSIC ? Color.parseColor("#212121") : Color.WHITE;
    }

    public int secondaryTextColor() {
        return this == MATERIAL_CLASSIC ? Color.parseColor("#757575") : Color.parseColor("#AAAAAA");
    }

    /** Converts an int color to a "#RRGGBB" hex string, since
     *  LiveGraphView.setGraphColor() takes a hex string rather than an int
     *  (kept that way originally since most call sites already had hex
     *  literals from the M3 accent palette). */
    public static String toHex(int colorInt) {
        return String.format("#%06X", (0xFFFFFF & colorInt));
    }

    public static KernelManagerTheme fromPrefsValue(String value) {
        try { return KernelManagerTheme.valueOf(value); }
        catch (Exception e) { return MODERN; }
    }
}
