/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.kernelmanager.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * LiveGraphView — scrolling ring-buffer graph, M3 Expressive styling.
 *
 * Corner label visibility: ON by default, suited to compact dashboard tiles
 * where the number is the only place that value is shown. Detail screens
 * (CpuDetailsActivity, GpuDetailsActivity, etc.) already spell the same
 * value out in a full text row below/beside the graph, so the corner label
 * there is redundant clutter — call setShowLabel(false) in those screens.
 *
 * Unit formatting (setUnit):
 *   "GHz" (raw kHz), "MHz" (raw Hz), "GB" (raw kB), "MB/s"/"KB/s" (raw KB/s),
 *   "mA" (raw mA), "fps" (integer fps), "" (raw K/M fallback).
 */
public final class LiveGraphView extends View {

    private static final int   MAX_POINTS        = 60;
    private static final float CORNER_RADIUS      = 16f;  // dp
    private static final float LABEL_SIZE_SP      = 9f;   // sp
    private static final float STROKE_WIDTH       = 2.5f; // dp
    private static final float LABEL_HALO_OFFSET  = 1f;   // dp
    private static final float CHIP_CORNER_RADIUS = 8f;   // dp
    private static final float CHIP_PAD_H         = 6f;   // dp
    private static final float CHIP_PAD_V         = 3f;   // dp

    private final float[] mData  = new float[MAX_POINTS];
    private int   mHead  = 0;
    private int   mCount = 0;

    private float[] mData2  = null;
    private int     mHead2  = 0;
    private int     mCount2 = 0;
    private int     mLineColor2 = Color.parseColor("#FF9100");

    private long    mMaxScale  = 100L;
    private int     mLineColor = Color.parseColor("#00E676");
    private String  mUnit      = "";
    private boolean mShowLabel = true;

    private float mLastGoodValue = 0f;

    private final Paint mBgPaint    = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinePaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLine2Paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFillPaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGridPaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mPeakPaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mChipPaint  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelHalo  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelFill  = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path  mLinePath   = new Path();
    private final Path  mLine2Path  = new Path();
    private final Path  mFillPath   = new Path();
    private final RectF mBgRect     = new RectF();
    private final RectF mChipRect   = new RectF();

    private LinearGradient mFillShader;
    private float mCornerPx;
    private float mChipCornerPx;
    private float mDensity;
    private float mHaloOffsetPx;
    private float mChipPadHPx, mChipPadVPx;

    public LiveGraphView(Context context) {
        super(context);
        init(context);
    }

    public LiveGraphView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        mDensity      = context.getResources().getDisplayMetrics().density;
        float sp      = context.getResources().getDisplayMetrics().scaledDensity;
        mCornerPx     = CORNER_RADIUS * mDensity;
        mChipCornerPx = CHIP_CORNER_RADIUS * mDensity;
        mHaloOffsetPx = LABEL_HALO_OFFSET * mDensity;
        mChipPadHPx   = CHIP_PAD_H * mDensity;
        mChipPadVPx   = CHIP_PAD_V * mDensity;

        mBgPaint.setStyle(Paint.Style.FILL);
        mBgPaint.setColor(0x0C000000);

        mLinePaint.setStyle(Paint.Style.STROKE);
        mLinePaint.setStrokeWidth(STROKE_WIDTH * mDensity);
        mLinePaint.setStrokeCap(Paint.Cap.ROUND);
        mLinePaint.setStrokeJoin(Paint.Join.ROUND);
        mLinePaint.setColor(mLineColor);

        mLine2Paint.setStyle(Paint.Style.STROKE);
        mLine2Paint.setStrokeWidth(STROKE_WIDTH * mDensity);
        mLine2Paint.setStrokeCap(Paint.Cap.ROUND);
        mLine2Paint.setStrokeJoin(Paint.Join.ROUND);
        mLine2Paint.setColor(mLineColor2);

        mFillPaint.setStyle(Paint.Style.FILL);

        mGridPaint.setStyle(Paint.Style.STROKE);
        mGridPaint.setStrokeWidth(mDensity * 0.5f);
        mGridPaint.setColor(0x20808080);

        mPeakPaint.setStyle(Paint.Style.STROKE);
        mPeakPaint.setStrokeWidth(mDensity);
        mPeakPaint.setPathEffect(
                new android.graphics.DashPathEffect(
                        new float[]{5f * mDensity, 4f * mDensity}, 0f));

        mChipPaint.setStyle(Paint.Style.FILL);

        float labelSizePx = LABEL_SIZE_SP * sp;

        mLabelHalo.setStyle(Paint.Style.FILL);
        mLabelHalo.setTextSize(labelSizePx);
        mLabelHalo.setTypeface(Typeface.MONOSPACE);
        mLabelHalo.setTextAlign(Paint.Align.RIGHT);

        mLabelFill.setStyle(Paint.Style.FILL);
        mLabelFill.setTextSize(labelSizePx);
        mLabelFill.setTypeface(Typeface.MONOSPACE);
        mLabelFill.setTextAlign(Paint.Align.RIGHT);

        applyLabelColors();
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public synchronized void updateValue(long value) {
        float f = (float) value;
        if (f > 0) mLastGoodValue = f;
        if (mCount < MAX_POINTS) { mData[mCount++] = f; }
        else { mData[mHead] = f; mHead = (mHead + 1) % MAX_POINTS; }
        postInvalidate();
    }

    public synchronized void updateValue(float value) {
        updateValue((long) value);
    }

    public synchronized void setDataPoints(float[] data) {
        if (data == null || data.length == 0) return;
        int len   = Math.min(data.length, MAX_POINTS);
        int start = data.length - len;
        for (int i = 0; i < len; i++) {
            mData[i] = data[start + i];
            if (mData[i] > 0) mLastGoodValue = mData[i];
        }
        mCount = len;
        mHead  = 0;
        postInvalidate();
    }

    public synchronized void setSecondaryDataPoints(float[] data, String hexColor) {
        if (data == null || data.length == 0) {
            mData2 = null;
            postInvalidate();
            return;
        }
        mLineColor2 = Color.parseColor(hexColor);
        mLine2Paint.setColor(mLineColor2);
        int len = Math.min(data.length, MAX_POINTS);
        if (mData2 == null) mData2 = new float[MAX_POINTS];
        int start = data.length - len;
        for (int i = 0; i < len; i++) mData2[i] = data[start + i];
        mCount2 = len;
        mHead2  = 0;
        postInvalidate();
    }

    public synchronized void updateSecondaryValue(float value) {
        if (mData2 == null) mData2 = new float[MAX_POINTS];
        if (mCount2 < MAX_POINTS) { mData2[mCount2++] = value; }
        else { mData2[mHead2] = value; mHead2 = (mHead2 + 1) % MAX_POINTS; }
        postInvalidate();
    }

    public void setMaxScale(long maxScale) {
        mMaxScale = maxScale > 0 ? maxScale : 100L;
        postInvalidate();
    }

    public void setGraphColor(String hexColor) {
        mLineColor = Color.parseColor(hexColor);
        mLinePaint.setColor(mLineColor);
        mPeakPaint.setColor((mLineColor & 0x00FFFFFF) | 0x55000000);
        applyLabelColors();
        if (getWidth() > 0 && getHeight() > 0) rebuildShader();
        postInvalidate();
    }

    public void setUnit(String unit) {
        mUnit = unit != null ? unit : "";
    }

    /**
     * Overrides the graph's corner radius (and, proportionally, its value
     * chip's radius) at runtime. Added for the flashback dashboard themes —
     * Holo and Gingerbread want completely square corners (0dp), Material
     * Classic wants its original modest 4dp rounding, both a long way from
     * the default 16dp M3 "large" shape token this view normally uses.
     */
    public void setCornerRadius(float radiusDp) {
        mCornerPx     = radiusDp * mDensity;
        mChipCornerPx = Math.max(0f, radiusDp * mDensity * 0.5f);
        postInvalidate();
    }

    /**
     * Show or hide the corner value chip. Defaults to true (compact
     * dashboard tiles rely on it since it's their only numeric readout).
     * Detail screens that already show the value in a full text row should
     * call setShowLabel(false) to avoid a redundant number floating on the
     * graph itself.
     */
    public void setShowLabel(boolean show) {
        mShowLabel = show;
        postInvalidate();
    }

    // ── Label color ───────────────────────────────────────────────────────────

    private void applyLabelColors() {
        float luminance = perceivedLuminance(mLineColor);
        mChipPaint.setColor((mLineColor & 0x00FFFFFF) | 0x33000000);
        if (luminance < 0.15f) {
            mLabelHalo.setColor((mLineColor & 0x00FFFFFF) | 0xE0000000);
            mLabelFill.setColor(0xFFFFFFFF);
        } else {
            mLabelHalo.setColor(0xE0000000);
            mLabelFill.setColor(mLineColor);
        }
    }

    private static float perceivedLuminance(int color) {
        float r = Color.red(color)   / 255f;
        float g = Color.green(color) / 255f;
        float b = Color.blue(color)  / 255f;
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    // ── Label formatting ──────────────────────────────────────────────────────

    private String formatLabel(float v) {
        switch (mUnit) {
            case "GHz":
                return String.format("%.2f GHz", v / 1_000_000f);
            case "MHz":
                return String.format("%.0f MHz", v / 1_000_000f);
            case "GB":
                return String.format("%.1f GB", v / 1_048_576f);
            case "MB":
                return String.format("%.0f MB", v / 1_024f);
            case "mA":
                return String.format("%.0f mA", v);
            case "MB/s":
            case "KB/s":
                if (v >= 1_024f) return String.format("%.1f MB/s", v / 1_024f);
                return String.format("%.0f KB/s", v);
            case "fps":
                return String.format("%.0f fps", v);
            default:
                if (v >= 1_000_000f) return String.format("%.1fM", v / 1_000_000f);
                if (v >= 1_000f)     return String.format("%.0fK", v / 1_000f);
                if (v < 10f)         return String.format("%.1f",  v);
                return String.format("%.0f", v);
        }
    }

    // ── Size / shader ─────────────────────────────────────────────────────────

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (w > 0 && h > 0) rebuildShader();
    }

    private void rebuildShader() {
        int top    = (mLineColor & 0x00FFFFFF) | 0x44000000;
        int bottom = Color.TRANSPARENT;
        mFillShader = new LinearGradient(
                0, 0, 0, getHeight(), top, bottom, Shader.TileMode.CLAMP);
        mFillPaint.setShader(mFillShader);
        mBgRect.set(0, 0, getWidth(), getHeight());
    }

    // ── Drawing ───────────────────────────────────────────────────────────────

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;

        canvas.drawRoundRect(mBgRect, mCornerPx, mCornerPx, mBgPaint);

        for (int i = 1; i <= 3; i++) {
            canvas.drawLine(0, h * i / 4f, w, h * i / 4f, mGridPaint);
        }

        synchronized (this) {
            if (mCount >= 2) {
                buildPath(mLinePath, mFillPath, mData, mHead, mCount, w, h);
                canvas.drawPath(mFillPath, mFillPaint);
                canvas.drawPath(mLinePath, mLinePaint);

                float peakY = peakY(mData, mHead, mCount, h);
                if (peakY < h * 0.95f) {
                    canvas.drawLine(0, peakY, w, peakY, mPeakPaint);
                }
            }

            if (mData2 != null && mCount2 >= 2) {
                buildPathLineOnly(mLine2Path, mData2, mHead2, mCount2, w, h);
                canvas.drawPath(mLine2Path, mLine2Paint);
            }

            if (mShowLabel && mLastGoodValue > 0) {
                drawChipLabel(canvas, formatLabel(mLastGoodValue), w, h);
            }
        }
    }

    private void drawChipLabel(Canvas canvas, String label, int w, int h) {
        float textWidth  = mLabelFill.measureText(label);
        float textHeight = mLabelFill.getTextSize();

        float chipRight  = w - 4f * mDensity;
        float chipTop    = 4f * mDensity;
        float chipLeft   = chipRight - textWidth - (mChipPadHPx * 2f);
        float chipBottom = chipTop + textHeight + (mChipPadVPx * 2f);

        mChipRect.set(chipLeft, chipTop, chipRight, chipBottom);
        canvas.drawRoundRect(mChipRect, mChipCornerPx, mChipCornerPx, mChipPaint);

        float textX = chipRight - mChipPadHPx;
        float textY = chipTop + mChipPadVPx + textHeight - (textHeight * 0.18f);

        drawOutlinedLabel(canvas, label, textX, textY);
    }

    private void drawOutlinedLabel(Canvas canvas, String label, float x, float y) {
        float o = mHaloOffsetPx;
        canvas.drawText(label, x - o, y - o, mLabelHalo);
        canvas.drawText(label, x,     y - o, mLabelHalo);
        canvas.drawText(label, x + o, y - o, mLabelHalo);
        canvas.drawText(label, x - o, y,     mLabelHalo);
        canvas.drawText(label, x + o, y,     mLabelHalo);
        canvas.drawText(label, x - o, y + o, mLabelHalo);
        canvas.drawText(label, x,     y + o, mLabelHalo);
        canvas.drawText(label, x + o, y + o, mLabelHalo);
        canvas.drawText(label, x,     y,     mLabelFill);
    }

    // ── Path builders ─────────────────────────────────────────────────────────

    private void buildPath(Path linePath, Path fillPath,
                           float[] data, int head, int count,
                           int w, int h) {
        linePath.reset();
        fillPath.reset();
        float stepX = (float) w / (MAX_POINTS - 1);
        float finalX = 0f, finalY = h;

        for (int i = 0; i < count; i++) {
            int   ring = (head + i) % MAX_POINTS;
            float x    = i * stepX;
            float y    = h - clamp((data[ring] / mMaxScale) * h, 0, h);
            finalX = x; finalY = y;

            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, h);
                fillPath.lineTo(x, y);
            } else {
                float prevX = (i - 1) * stepX;
                float prevY = h - clamp((data[(head + i - 1) % MAX_POINTS] / mMaxScale) * h, 0, h);
                float midX  = (prevX + x) / 2f;
                float midY  = (prevY + y) / 2f;
                linePath.quadTo(prevX, prevY, midX, midY);
                fillPath.quadTo(prevX, prevY, midX, midY);
            }
        }
        linePath.lineTo(finalX, finalY);
        fillPath.lineTo(finalX, finalY);
        fillPath.lineTo(finalX, h);
        fillPath.close();
    }

    private void buildPathLineOnly(Path path,
                                   float[] data, int head, int count,
                                   int w, int h) {
        path.reset();
        float stepX = (float) w / (MAX_POINTS - 1);
        for (int i = 0; i < count; i++) {
            float x = i * stepX;
            float y = h - clamp((data[(head + i) % MAX_POINTS] / mMaxScale) * h, 0, h);
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                float prevX = (i - 1) * stepX;
                float prevY = h - clamp((data[(head + i - 1) % MAX_POINTS] / mMaxScale) * h, 0, h);
                path.quadTo(prevX, prevY, (prevX + x) / 2f, (prevY + y) / 2f);
            }
        }
    }

    private float peakY(float[] data, int head, int count, int h) {
        float peak = h;
        for (int i = 0; i < count; i++) {
            float y = h - clamp((data[(head + i) % MAX_POINTS] / mMaxScale) * h, 0, h);
            if (y < peak) peak = y;
        }
        return peak;
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }
}
