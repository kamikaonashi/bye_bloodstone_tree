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
import androidx.preference.Preference
import org.lineageos.settings.display.DcDimming

class HBMModeSwitch(private val context: Context) : Preference.OnPreferenceChangeListener {
    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        // HBM and DC dimming are mutually exclusive
        if (DcDimming.isEnabled(context)) {
            return false
        }
        Hbm.set(context, newValue as Boolean)
        return true
    }
}
