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
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Scrolling ring-buffer graph, M3 Expressive styling.
 *
 * The corner label is on by default, suited to compact dashboard tiles where
 * the number is the only place that value is shown. Detail screens already
 * spell the same value out in a text row, so they call setShowLabel(false).
 *
 * Unit formatting (setUnit):
 *   "GHz" (raw kHz), "MHz" (raw Hz), "GB" (raw kB), "MB/s"/"KB/s" (raw KB/s),
 *   "mA" (raw mA), "fps" (integer fps), "" (raw K/M fallback).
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

        operator fun get(i: Int) = data[(head + i) % MAX_POINTS]
    }

    private val series = Series()
    private var series2: Series? = null

    private var maxScale = 100L
    private var lineColor = Color.parseColor("#00E676")
    private var lineColor2 = Color.parseColor("#FF9100")
    private var unit = ""
    private var showLabel = true

    private var lastGoodValue = 0f

    private val density = context.resources.displayMetrics.density
    private var cornerPx = CORNER_RADIUS * density
    private var chipCornerPx = CHIP_CORNER_RADIUS * density
    private val haloOffsetPx = LABEL_HALO_OFFSET * density
    private val chipPadHPx = CHIP_PAD_H * density
    private val chipPadVPx = CHIP_PAD_V * density

    private fun strokePaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_WIDTH * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    private fun labelPaint(sizePx: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textSize = sizePx
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x0C000000
    }
    private val linePaint = strokePaint(lineColor)
    private val line2Paint = strokePaint(lineColor2)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 0.5f
        color = 0x20808080
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        pathEffect = DashPathEffect(floatArrayOf(5f * density, 4f * density), 0f)
    }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val labelSizePx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, LABEL_SIZE_SP, context.resources.displayMetrics
    )
    private val labelHalo = labelPaint(labelSizePx)
    private val labelFill = labelPaint(labelSizePx)

    private val linePath = Path()
    private val line2Path = Path()
    private val fillPath = Path()
    private val bgRect = RectF()
    private val chipRect = RectF()

    init {
        applyLabelColors()
    }

    // ── Public API ────────────────────────────────────────────────────────────

    @Synchronized
    fun updateValue(value: Float) {
        if (value > 0) lastGoodValue = value
        series.add(value)
        postInvalidate()
    }

    fun updateValue(value: Long) = updateValue(value.toFloat())

    @Synchronized
    fun setDataPoints(data: FloatArray) {
        if (data.isEmpty()) return
        series.set(data)
        data.lastOrNull { it > 0 }?.let { lastGoodValue = it }
        postInvalidate()
    }

    @Synchronized
    fun setSecondaryDataPoints(data: FloatArray?, hexColor: String) {
        if (data == null || data.isEmpty()) {
            series2 = null
            postInvalidate()
            return
        }
        lineColor2 = Color.parseColor(hexColor)
        line2Paint.color = lineColor2
        (series2 ?: Series().also { series2 = it }).set(data)
        postInvalidate()
    }

    @Synchronized
    fun updateSecondaryValue(value: Float) {
        (series2 ?: Series().also { series2 = it }).add(value)
        postInvalidate()
    }

    fun setMaxScale(maxScale: Long) {
        this.maxScale = if (maxScale > 0) maxScale else 100L
        postInvalidate()
    }

    fun setGraphColor(hexColor: String) {
        lineColor = Color.parseColor(hexColor)
        linePaint.color = lineColor
        peakPaint.color = (lineColor and 0x00FFFFFF) or 0x55000000
        applyLabelColors()
        if (width > 0 && height > 0) rebuildShader()
        postInvalidate()
    }

    fun setUnit(unit: String?) {
        this.unit = unit.orEmpty()
    }

    /**
     * Overrides the graph's corner radius (and, proportionally, its value
     * chip's radius). The flashback dashboard themes want square or only
     * slightly rounded corners instead of the default 16dp.
     */
    fun setCornerRadius(radiusDp: Float) {
        cornerPx = radiusDp * density
        chipCornerPx = max(0f, radiusDp * density * 0.5f)
        postInvalidate()
    }

    /** Show or hide the corner value chip. */
    fun setShowLabel(show: Boolean) {
        showLabel = show
        postInvalidate()
    }

    // ── Label color ───────────────────────────────────────────────────────────

    private fun applyLabelColors() {
        chipPaint.color = (lineColor and 0x00FFFFFF) or 0x33000000
        if (perceivedLuminance(lineColor) < 0.15f) {
            labelHalo.color = (lineColor and 0x00FFFFFF) or 0xE0000000.toInt()
            labelFill.color = 0xFFFFFFFF.toInt()
        } else {
            labelHalo.color = 0xE0000000.toInt()
            labelFill.color = lineColor
        }
    }

    private fun perceivedLuminance(color: Int): Float {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    // ── Label formatting ──────────────────────────────────────────────────────

    private fun formatLabel(v: Float): String = when (unit) {
        "GHz" -> format("%.2f GHz", v / 1_000_000f)
        "MHz" -> format("%.0f MHz", v / 1_000_000f)
        "GB" -> format("%.1f GB", v / 1_048_576f)
        "MB" -> format("%.0f MB", v / 1_024f)
        "mA" -> format("%.0f mA", v)
        "MB/s", "KB/s" ->
            if (v >= 1_024f) format("%.1f MB/s", v / 1_024f) else format("%.0f KB/s", v)
        "fps" -> format("%.0f fps", v)
        else -> when {
            v >= 1_000_000f -> format("%.1fM", v / 1_000_000f)
            v >= 1_000f -> format("%.0fK", v / 1_000f)
            v < 10f -> format("%.1f", v)
            else -> format("%.0f", v)
        }
    }

    private fun format(pattern: String, value: Float) = String.format(Locale.getDefault(), pattern, value)

    // ── Size / shader ─────────────────────────────────────────────────────────

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        if (w > 0 && h > 0) rebuildShader()
    }

    private fun rebuildShader() {
        val top = (lineColor and 0x00FFFFFF) or 0x44000000
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, height.toFloat(), top, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        bgRect.set(0f, 0f, width.toFloat(), height.toFloat())
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w == 0 || h == 0) return

        canvas.drawRoundRect(bgRect, cornerPx, cornerPx, bgPaint)

        for (i in 1..3) {
            canvas.drawLine(0f, h * i / 4f, w.toFloat(), h * i / 4f, gridPaint)
        }

        synchronized(this) {
            if (series.count >= 2) {
                buildPath(linePath, fillPath, series, w, h)
                canvas.drawPath(fillPath, fillPaint)
                canvas.drawPath(linePath, linePaint)

                val peakY = (0 until series.count).minOf { yFor(series[it], h) }
                if (peakY < h * 0.95f) {
                    canvas.drawLine(0f, peakY, w.toFloat(), peakY, peakPaint)
                }
            }

            series2?.takeIf { it.count >= 2 }?.let {
                buildPath(line2Path, null, it, w, h)
                canvas.drawPath(line2Path, line2Paint)
            }

            if (showLabel && lastGoodValue > 0) {
                drawChipLabel(canvas, formatLabel(lastGoodValue), w)
            }
        }
    }

    private fun drawChipLabel(canvas: Canvas, label: String, w: Int) {
        val textWidth = labelFill.measureText(label)
        val textHeight = labelFill.textSize

        val chipRight = w - 4f * density
        val chipTop = 4f * density
        val chipLeft = chipRight - textWidth - chipPadHPx * 2f
        val chipBottom = chipTop + textHeight + chipPadVPx * 2f

        chipRect.set(chipLeft, chipTop, chipRight, chipBottom)
        canvas.drawRoundRect(chipRect, chipCornerPx, chipCornerPx, chipPaint)

        val textX = chipRight - chipPadHPx
        val textY = chipTop + chipPadVPx + textHeight - textHeight * 0.18f

        drawOutlinedLabel(canvas, label, textX, textY)
    }

    private fun drawOutlinedLabel(canvas: Canvas, label: String, x: Float, y: Float) {
        val o = haloOffsetPx
        for (dx in -1..1) {
            for (dy in -1..1) {
                if (dx != 0 || dy != 0) canvas.drawText(label, x + dx * o, y + dy * o, labelHalo)
            }
        }
        canvas.drawText(label, x, y, labelFill)
    }

    // ── Path builders ─────────────────────────────────────────────────────────

    private fun yFor(value: Float, h: Int): Float =
        h - (value / maxScale * h).coerceIn(0f, h.toFloat())

    /** Builds a smoothed line through the series, and the area below it if [fill] is given. */
    private fun buildPath(line: Path, fill: Path?, s: Series, w: Int, h: Int) {
        line.reset()
        fill?.reset()
        val stepX = w.toFloat() / (MAX_POINTS - 1)
        var finalX = 0f
        var finalY = h.toFloat()

        for (i in 0 until s.count) {
            val x = i * stepX
            val y = yFor(s[i], h)
            finalX = x
            finalY = y

            if (i == 0) {
                line.moveTo(x, y)
                fill?.moveTo(x, h.toFloat())
                fill?.lineTo(x, y)
            } else {
                val prevX = (i - 1) * stepX
                val prevY = yFor(s[i - 1], h)
                val midX = (prevX + x) / 2f
                val midY = (prevY + y) / 2f
                line.quadTo(prevX, prevY, midX, midY)
                fill?.quadTo(prevX, prevY, midX, midY)
            }
        }
        line.lineTo(finalX, finalY)
        fill?.apply {
            lineTo(finalX, finalY)
            lineTo(finalX, h.toFloat())
            close()
        }
    }

    private companion object {
        const val MAX_POINTS = 60
        const val CORNER_RADIUS = 16f // dp
        const val LABEL_SIZE_SP = 9f
        const val STROKE_WIDTH = 2.5f // dp
        const val LABEL_HALO_OFFSET = 1f // dp
        const val CHIP_CORNER_RADIUS = 8f // dp
        const val CHIP_PAD_H = 6f // dp
        const val CHIP_PAD_V = 3f // dp
    }
}
