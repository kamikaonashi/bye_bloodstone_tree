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

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.lineageos.settings.R
import org.lineageos.settings.kernelmanager.ui.LiveGraphView

/**
 * A metric detail screen: a hero card (label, big value, subtitle and live graph), a card of
 * stat rows, and optionally a titled list below. Subclasses fill these in, they only differ
 * in what they measure.
 */
abstract class MetricDetailActivity : BaseMetricActivity() {
    override val layoutRes = R.layout.activity_metric_detail

    protected lateinit var heroLabel: TextView
    protected lateinit var heroValue: TextView
    protected lateinit var heroSub: TextView
    protected lateinit var graph: LiveGraphView
    protected lateinit var legendA: TextView
    protected lateinit var legendB: TextView

    private lateinit var legend: View
    private lateinit var statsContainer: LinearLayout
    private lateinit var extraTitle: TextView
    private lateinit var extraContainer: LinearLayout
    private lateinit var footnote: TextView

    final override fun onViewsReady(root: View) {
        heroLabel = root.findViewById(R.id.hero_label)
        heroValue = root.findViewById(R.id.hero_value)
        heroSub = root.findViewById(R.id.hero_sub)
        graph = root.findViewById(R.id.hero_graph)
        legend = root.findViewById(R.id.legend)
        legendA = root.findViewById(R.id.legend_a)
        legendB = root.findViewById(R.id.legend_b)
        statsContainer = root.findViewById(R.id.stats_container)
        extraTitle = root.findViewById(R.id.extra_title)
        extraContainer = root.findViewById(R.id.extra_container)
        footnote = root.findViewById(R.id.footnote)
        graph.setShowScale(true)
        onDetailReady()
    }

    protected abstract fun onDetailReady()

    /** Adds a label/value row to the stats card and returns the value view. */
    protected fun addStat(label: String): TextView {
        val row = layoutInflater.inflate(R.layout.item_stat_row, statsContainer, false)
        row.findViewById<TextView>(R.id.stat_label).text = label
        statsContainer.addView(row)
        return row.findViewById(R.id.stat_value)
    }

    /** Shows the titled list container under the stats card and returns it. */
    protected fun showExtra(title: String): LinearLayout {
        extraTitle.text = title
        extraTitle.visibility = View.VISIBLE
        extraContainer.visibility = View.VISIBLE
        return extraContainer
    }

    protected fun showLegend(colorA: Int, colorB: Int) {
        legend.visibility = View.VISIBLE
        legendA.setTextColor(colorA)
        legendB.setTextColor(colorB)
    }

    protected fun setFootnote(text: String) {
        footnote.text = text
        footnote.visibility = View.VISIBLE
    }

    protected fun color(res: Int) = getColor(res)

    /** Adds a card row with a name, a value, a share bar and an optional detail line. */
    protected fun addBarRow(
        container: LinearLayout,
        name: String,
        value: String,
        tint: Int,
        percent: Int,
        detail: String? = null
    ) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_bar_row, container, false)
        row.findViewById<TextView>(R.id.bar_name).text = name
        row.findViewById<TextView>(R.id.bar_value).apply {
            text = value
            setTextColor(tint)
        }
        row.findViewById<ProgressBar>(R.id.bar_progress).apply {
            progress = percent.coerceIn(0, 100)
            progressTintList = android.content.res.ColorStateList.valueOf(tint)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(
                (tint and 0x00FFFFFF) or 0x33000000
            )
        }
        row.findViewById<TextView>(R.id.bar_detail).apply {
            if (detail != null) {
                text = detail
                visibility = View.VISIBLE
            }
        }
        container.addView(row)
    }
}
