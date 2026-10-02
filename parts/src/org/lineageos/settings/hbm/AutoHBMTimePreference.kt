/*
 * Copyright (C) 2016 The OmniROM Project
                 2023 The Evolution X Project
 * SPDX-License-Identifier: GPL-2.0-or-later
 */

package org.lineageos.settings.hbm

import android.content.Context
import android.util.AttributeSet
import androidx.preference.PreferenceManager
import org.lineageos.settings.widget.CustomSeekBarPreference

class AutoHBMTimePreference(context: Context, attrs: AttributeSet) :
    CustomSeekBarPreference(context, attrs) {

    init {
        interval = 1
        showSign = false
        units = ""
        continuousUpdates = false
        minValue = 1
        maxValue = 10
        defaultValueExists = true
        defaultVal = 1
        current = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(HBMFragment.KEY_HBM_DISABLE_TIME, "1")!!.toInt()

        isPersistent = false
    }

    override fun changeValue(newValue: Int) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(HBMFragment.KEY_HBM_DISABLE_TIME, newValue.toString()).commit()
    }
}
