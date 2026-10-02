/*
* Copyright (C) 2016 The OmniROM Project
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 2 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see <http://www.gnu.org/licenses/>.
*
*/
package org.lineageos.settings.hbm

import android.content.Context
import android.util.AttributeSet
import androidx.preference.PreferenceManager
import org.lineageos.settings.widget.CustomSeekBarPreference

class AutoHBMThresholdPreference(context: Context, attrs: AttributeSet) :
    CustomSeekBarPreference(context, attrs) {

    init {
        interval = 1000
        showSign = false
        units = ""
        continuousUpdates = false
        minValue = 0
        maxValue = 60000
        defaultValueExists = true
        defaultVal = 20000
        current = PreferenceManager.getDefaultSharedPreferences(context)
            .getString(HBMFragment.KEY_AUTO_HBM_THRESHOLD, "20000")!!.toInt()

        isPersistent = false
    }

    override fun changeValue(newValue: Int) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(HBMFragment.KEY_AUTO_HBM_THRESHOLD, newValue.toString()).commit()
    }
}
