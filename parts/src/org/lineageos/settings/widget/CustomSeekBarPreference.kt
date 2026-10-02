/*
 * Copyright (C) 2016 The CyanogenMod Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.widget

import android.content.Context
import android.graphics.PorterDuff
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.res.TypedArrayUtils
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import org.lineageos.settings.R

open class CustomSeekBarPreference(
    context: Context,
    attrs: AttributeSet,
    defStyleAttr: Int,
    defStyleRes: Int
) : Preference(context, attrs, defStyleAttr, defStyleRes), SeekBar.OnSeekBarChangeListener {

    constructor(context: Context, attrs: AttributeSet, defStyleAttr: Int) :
        this(context, attrs, defStyleAttr, 0)

    constructor(context: Context, attrs: AttributeSet) : this(
        context, attrs,
        TypedArrayUtils.getAttr(
            context,
            androidx.preference.R.attr.preferenceStyle,
            android.R.attr.preferenceStyle
        )
    )

    protected val tag: String = javaClass.name

    protected var interval = 1
    protected var showSign = false
    protected var units = ""
    protected var continuousUpdates = false

    protected var minValue = 0
    protected var maxValue = 100
    protected var defaultValueExists = false
    protected var defaultVal = 0
    protected var defaultValueTextExists = false
    protected var defaultValueText: String? = null

    protected var current = 0

    protected var valueTextView: TextView? = null
    protected var resetImageView: ImageView? = null
    protected var minusImageView: ImageView? = null
    protected var plusImageView: ImageView? = null
    protected val seekBar = SeekBar(context, attrs)

    protected var trackingTouch = false
    protected var trackingValue = 0

    init {
        val a = context.obtainStyledAttributes(attrs, R.styleable.CustomSeekBarPreference)
        try {
            showSign = a.getBoolean(R.styleable.CustomSeekBarPreference_showSign, showSign)
            a.getString(R.styleable.CustomSeekBarPreference_units)?.let { units = " $it" }
            continuousUpdates = a.getBoolean(
                R.styleable.CustomSeekBarPreference_continuousUpdates, continuousUpdates
            )
            val text = a.getString(R.styleable.CustomSeekBarPreference_defaultValueText)
            defaultValueTextExists = !text.isNullOrEmpty()
            if (defaultValueTextExists) {
                defaultValueText = text
            }
        } finally {
            a.recycle()
        }

        try {
            attrs.getAttributeValue(SETTINGS_NS, "interval")?.let { interval = it.toInt() }
        } catch (e: Exception) {
            Log.e(tag, "Invalid interval value", e)
        }
        minValue = attrs.getAttributeIntValue(SETTINGS_NS, "min", minValue)
        maxValue = attrs.getAttributeIntValue(ANDROIDNS, "max", maxValue)
        if (maxValue < minValue) {
            maxValue = minValue
        }
        val defValue = attrs.getAttributeValue(ANDROIDNS, "defaultValue")
        defaultValueExists = !defValue.isNullOrEmpty()
        if (defaultValueExists) {
            defaultVal = getLimitedValue(defValue.toInt())
            current = defaultVal
        } else {
            current = minValue
        }

        layoutResource = R.layout.preference_custom_seekbar
    }

    override fun onDependencyChanged(dependency: Preference, disableDependent: Boolean) {
        super.onDependencyChanged(dependency, disableDependent)
        setShouldDisableView(true)
        seekBar.isEnabled = !disableDependent
        resetImageView?.isEnabled = !disableDependent
        plusImageView?.isEnabled = !disableDependent
        minusImageView?.isEnabled = !disableDependent
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        try {
            // move our seekbar to the new view we've been given
            val oldContainer = seekBar.parent
            val newContainer = holder.findViewById(R.id.seekbar) as ViewGroup
            if (oldContainer !== newContainer) {
                (oldContainer as? ViewGroup)?.removeView(seekBar)
                // remove the existing seekbar (there may not be one) and add ours
                newContainer.removeAllViews()
                newContainer.addView(
                    seekBar, ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        } catch (e: Exception) {
            Log.e(tag, "Error binding view: $e")
        }

        seekBar.max = getSeekValue(maxValue)
        seekBar.progress = getSeekValue(current)
        seekBar.isEnabled = isEnabled

        valueTextView = holder.findViewById(R.id.value) as TextView
        val reset = holder.findViewById(R.id.reset) as ImageView
        val minus = holder.findViewById(R.id.minus) as ImageView
        val plus = holder.findViewById(R.id.plus) as ImageView
        resetImageView = reset
        minusImageView = minus
        plusImageView = plus

        updateValueViews()

        seekBar.setOnSeekBarChangeListener(this)
        reset.setOnClickListener {
            Toast.makeText(
                context,
                context.getString(
                    R.string.custom_seekbar_default_value_to_set, getTextValue(defaultVal)
                ),
                Toast.LENGTH_LONG
            ).show()
        }
        reset.setOnLongClickListener {
            setValue(defaultVal, true)
            true
        }
        minus.setOnClickListener { setValue(current - interval, true) }
        minus.setOnLongClickListener {
            setValue(
                if (maxValue - minValue > interval * 2 && maxValue + minValue < current * 2) {
                    Math.floorDiv(maxValue + minValue, 2)
                } else {
                    minValue
                },
                true
            )
            true
        }
        plus.setOnClickListener { setValue(current + interval, true) }
        plus.setOnLongClickListener {
            setValue(
                if (maxValue - minValue > interval * 2 && maxValue + minValue > current * 2) {
                    -1 * Math.floorDiv(-1 * (maxValue + minValue), 2)
                } else {
                    maxValue
                },
                true
            )
            true
        }
    }

    protected fun getLimitedValue(v: Int): Int = v.coerceIn(minValue, maxValue)

    protected fun getSeekValue(v: Int): Int = 0 - Math.floorDiv(minValue - v, interval)

    protected fun getTextValue(v: Int): String {
        if (defaultValueTextExists && defaultValueExists && v == defaultVal) {
            return defaultValueText.orEmpty()
        }
        return (if (showSign && v > 0) "+" else "") + v + units
    }

    protected fun updateValueViews() {
        val defaultSuffix = " (" + context.getString(R.string.custom_seekbar_default_value) + ")"
        valueTextView?.text = when {
            !trackingTouch || continuousUpdates -> {
                if (defaultValueTextExists && defaultValueExists && current == defaultVal) {
                    defaultValueText + defaultSuffix
                } else {
                    context.getString(R.string.custom_seekbar_value, getTextValue(current)) +
                        if (defaultValueExists && current == defaultVal) defaultSuffix else ""
                }
            }
            defaultValueTextExists && defaultValueExists && trackingValue == defaultVal ->
                "[$defaultValueText]"
            else -> context.getString(
                R.string.custom_seekbar_value, "[" + getTextValue(trackingValue) + "]"
            )
        }

        resetImageView?.visibility =
            if (!defaultValueExists || current == defaultVal || trackingTouch) {
                View.INVISIBLE
            } else {
                View.VISIBLE
            }
        minusImageView?.let { updateStepButton(it, current == minValue || trackingTouch) }
        plusImageView?.let { updateStepButton(it, current == maxValue || trackingTouch) }
    }

    private fun updateStepButton(view: ImageView, disabled: Boolean) {
        view.isClickable = !disabled
        if (disabled) {
            view.setColorFilter(
                context.getColor(R.color.disabled_text_color), PorterDuff.Mode.MULTIPLY
            )
        } else {
            view.clearColorFilter()
        }
    }

    /** Hook for subclasses, called when a new value was accepted. */
    protected open fun changeValue(newValue: Int) {}

    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        val newValue = getLimitedValue(minValue + progress * interval)
        if (trackingTouch && !continuousUpdates) {
            trackingValue = newValue
            updateValueViews()
        } else if (current != newValue) {
            // change rejected, revert to the previous value
            if (!callChangeListener(newValue)) {
                this.seekBar.progress = getSeekValue(current)
                return
            }
            // change accepted, store it
            changeValue(newValue)
            persistInt(newValue)

            current = newValue
            updateValueViews()
        }
    }

    override fun onStartTrackingTouch(seekBar: SeekBar) {
        trackingValue = current
        trackingTouch = true
    }

    override fun onStopTrackingTouch(seekBar: SeekBar) {
        trackingTouch = false
        if (!continuousUpdates) {
            onProgressChanged(seekBar, getSeekValue(trackingValue), false)
        }
        notifyChanged()
    }

    override fun onSetInitialValue(restoreValue: Boolean, defaultVal: Any?) {
        if (restoreValue) {
            current = getPersistedInt(current)
        }
    }

    override fun setDefaultValue(defaultVal: Any?) {
        if (defaultVal is Int) {
            setDefaultValue(defaultVal, true)
        } else {
            setDefaultValue(defaultVal?.toString(), true)
        }
    }

    fun setDefaultValue(newValue: Int, update: Boolean) {
        val limited = getLimitedValue(newValue)
        if (!defaultValueExists || defaultVal != limited) {
            defaultValueExists = true
            defaultVal = limited
            if (update) {
                updateValueViews()
            }
        }
    }

    fun setDefaultValue(newValue: String?, update: Boolean) {
        if (defaultValueExists && newValue.isNullOrEmpty()) {
            defaultValueExists = false
            if (update) {
                updateValueViews()
            }
        } else if (!newValue.isNullOrEmpty()) {
            setDefaultValue(newValue.toInt(), update)
        }
    }

    fun setValue(newValue: Int) {
        current = getLimitedValue(newValue)
        seekBar.progress = getSeekValue(current)
    }

    fun setValue(newValue: Int, update: Boolean) {
        val limited = getLimitedValue(newValue)
        if (current != limited) {
            if (update) {
                seekBar.progress = getSeekValue(limited)
            } else {
                current = limited
            }
        }
    }

    fun getValue(): Int = current

    fun refresh(newValue: Int) = setValue(newValue, true)

    private companion object {
        const val SETTINGS_NS = "http://schemas.android.com/apk/res/com.android.settings"
        const val ANDROIDNS = "http://schemas.android.com/apk/res/android"
    }
}
