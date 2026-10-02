/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import org.lineageos.settings.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Scrolling 60 sample graph in the style of the Windows task manager: a filled line on a
 * faint grid, newest sample on the right. Lives inside a card, so it draws no background.
 *
 * Two modes:
 *  - compact (dashboard tiles): just the line and its fill, edge to edge.
 *  - full (detail screens): grid, a peak marker and the scale in the top left corner.
 *
 * The scale is either fixed ([setMaxScale]) or follows the data ([setAutoScale]), which keeps
 * bursty values like network speed readable instead of a flat line near zero.
 *
 * [setUnit] selects how the scale label is formatted:
 *   "GHz" (raw kHz), "MHz" (raw Hz), "GB" (raw kB), "MB/s" (raw KB/s), "mA", "%", "" (K/M).
 */
class LiveGraphView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Fixed-size ring of samples, oldest first when iterated. */
    private class Series {
        val data = FloatArray(MAX_POINTS)
        var head = 0
        var count = 0

        fun add(value: Float) {
            if (count < MAX_POINTS) {
                data[count++] = value
            } else {
                data[head] = value
                head = (head + 1) % MAX_POINTS
            }
        }

        fun set(values: FloatArray) {
            val len = min(values.size, MAX_POINTS)
            values.copyInto(data, 0, values.size - len, values.size)
            count = len
            head = 0
        }

        fun peak(): Float {
            var m = 0f
            for (i in 0 until count) m = max(m, get(i))
            return m
        }

        operator fun get(i: Int) = data[(head + i) % MAX_POINTS]
    }

    private val series = Series()
    private var series2: Series? = null

    private var maxScale = 100f
    private var autoScaleFloor = 0f
    private var unit = ""
    private var compact = false
    private var showScale = false

    private var lineColor = context.getColor(R.color.km_cpu)
    private var lineColor2 = context.getColor(R.color.km_net)

    private val density = context.resources.displayMetrics.density

    private val linePaint = strokePaint(lineColor, 2f)
    private val line2Paint = strokePaint(lineColor2, 2f)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fill2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = context.getColor(R.color.km_outline)
        alpha = 110
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 10f, context.resources.displayMetrics
        )
        color = context.getColor(R.color.km_on_surface_variant)
    }

    private val linePath = Path()
    private val fillPath = Path()

    private fun strokePaint(color: Int, widthDp: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = widthDp * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    // ── Public API ────────────────────────────────────────────────────────────

    @Synchronized
    fun updateValue(value: Float) {
        series.add(value)
        postInvalidate()
    }

    fun updateValue(value: Long) = updateValue(value.toFloat())

    @Synchronized
    fun setDataPoints(data: FloatArray) {
        if (data.isEmpty()) return
        series.set(data)
        postInvalidate()
    }

    @Synchronized
    fun updateSecondaryValue(value: Float) {
        (series2 ?: Series().also { series2 = it }).add(value)
        postInvalidate()
    }

    @Synchronized
    fun setSecondaryDataPoints(data: FloatArray) {
        if (data.isEmpty()) return
        (series2 ?: Series().also { series2 = it }).set(data)
        postInvalidate()
    }

    /** Fixed upper bound of the graph. */
    fun setMaxScale(maxScale: Long) {
        this.maxScale = if (maxScale > 0) maxScale.toFloat() else 100f
        autoScaleFloor = 0f
        postInvalidate()
    }

    /** The scale follows the highest visible sample, but never drops below [floor]. */
    fun setAutoScale(floor: Long) {
        autoScaleFloor = floor.toFloat()
        postInvalidate()
    }

    fun setGraphColor(color: Int) {
        lineColor = color
        linePaint.color = color
        rebuildShaders()
        postInvalidate()
    }

    fun setSecondaryColor(color: Int) {
        lineColor2 = color
        line2Paint.color = color
        rebuildShaders()
        postInvalidate()
    }

    fun setUnit(unit: String?) {
        this.unit = unit.orEmpty()
    }

    /** Compact mode drops grid, peak marker and scale, for small dashboard tiles. */
    fun setCompact(compact: Boolean) {
        this.compact = compact
        linePaint.strokeWidth = (if (compact) 1.75f else 2f) * density
        line2Paint.strokeWidth = linePaint.strokeWidth
        postInvalidate()
    }

    /** Draws the current scale maximum in the top left corner. */
    fun setShowScale(show: Boolean) {
        showScale = show
        postInvalidate()
    }

    // ── Formatting ────────────────────────────────────────────────────────────

    private fun formatScale(v: Float): String = when (unit) {
        "GHz" -> format("%.1f GHz", v / 1_000_000f)
        "MHz" -> format("%.0f MHz", v / 1_000_000f)
        "GB" -> format("%.1f GB", v / 1_048_576f)
        "mA" -> format("%.0f mA", v)
        "%" -> format("%.0f%%", v)
        "MB/s" -> if (v >= 1_024f) format("%.1f MB/s", v / 1_024f) else format("%.0f KB/s", v)
        else -> when {
            v >= 1_000_000f -> format("%.1fM", v / 1_000_000f)
            v >= 1_000f -> format("%.0fK", v / 1_000f)
            else -> format("%.0f", v)
        }
    }

    private fun format(pattern: String, value: Float) =
        String.format(Locale.getDefault(), pattern, value)

    // ── Drawing ───────────────────────────────────────────────────────────────

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (height <= 0) return
        fillPaint.shader = gradient(lineColor)
        fill2Paint.shader = gradient(lineColor2)
    }

    private fun gradient(color: Int) = LinearGradient(
        0f, 0f, 0f, height.toFloat(),
        (color and 0x00FFFFFF) or 0x55000000, Color.TRANSPARENT, Shader.TileMode.CLAMP
    )

    /** Upper bound in use: the fixed scale, or the visible peak with 20% headroom. */
    private fun effectiveMax(): Float {
        if (autoScaleFloor <= 0f) return maxScale
        val peak = max(series.peak(), series2?.peak() ?: 0f)
        return max(autoScaleFloor, peak * 1.2f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return

        if (!compact) {
            for (i in 1..3) canvas.drawLine(0f, h * i / 4f, w, h * i / 4f, gridPaint)
        }

        synchronized(this) {
            val scale = effectiveMax()

            series2?.takeIf { it.count >= 2 }?.let {
                buildPath(it, scale, w, h)
                canvas.drawPath(fillPath, fill2Paint)
                canvas.drawPath(linePath, line2Paint)
            }
            if (series.count >= 2) {
                buildPath(series, scale, w, h)
                canvas.drawPath(fillPath, fillPaint)
                canvas.drawPath(linePath, linePaint)
            }

            if (showScale && !compact) {
                canvas.drawText(
                    formatScale(scale), 12f * density, 6f * density - textPaint.ascent(), textPaint
                )
            }
        }
    }

    /** Builds [linePath] through the series and [fillPath], the area below it. */
    private fun buildPath(s: Series, scale: Float, w: Float, h: Float) {
        linePath.reset()
        fillPath.reset()
        val stepX = w / (MAX_POINTS - 1)
        // Keep the stroke inside the view at both extremes.
        val pad = linePaint.strokeWidth
        fun yFor(v: Float) = h - pad - (v / scale).coerceIn(0f, 1f) * (h - 2 * pad)

        // Anchor right, so new samples enter from the right edge like the task manager.
        val offsetX = (MAX_POINTS - s.count) * stepX
        var lastX = offsetX
        var lastY = yFor(s[0])

        // Until the history fills the width, hold the first sample flat to the left edge.
        linePath.moveTo(0f, lastY)
        fillPath.moveTo(0f, h)
        fillPath.lineTo(0f, lastY)
        if (lastX > 0f) {
            linePath.lineTo(lastX, lastY)
            fillPath.lineTo(lastX, lastY)
        }
        for (i in 1 until s.count) {
            val x = offsetX + i * stepX
            val y = yFor(s[i])
            val midX = (lastX + x) / 2f
            val midY = (lastY + y) / 2f
            linePath.quadTo(lastX, lastY, midX, midY)
            fillPath.quadTo(lastX, lastY, midX, midY)
            lastX = x
            lastY = y
        }
        linePath.lineTo(lastX, lastY)
        fillPath.lineTo(lastX, lastY)
        fillPath.lineTo(lastX, h)
        fillPath.close()
    }

    private companion object {
        const val MAX_POINTS = 60
    }
}
