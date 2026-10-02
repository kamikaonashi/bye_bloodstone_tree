/*
* Copyright (C) 2018 The OmniROM Project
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
package org.lineageos.settings.display

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.preference.PreferenceManager
import org.lineageos.settings.hbm.Hbm
import org.lineageos.settings.utils.FileUtils

class DcDimmingTileService : TileService() {
    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                PreferenceManager.getDefaultSharedPreferences(context)
                    .edit().putBoolean(DcDimming.ENABLE_KEY, false).apply()
                updateUI(false)
                Hbm.forceOff(context)
            }
        }
    }

    private fun updateUI(enabled: Boolean) {
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenStateReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(screenStateReceiver)
    }

    override fun onStartListening() {
        super.onStartListening()
        updateUI(DcDimming.isEnabled(this))
    }

    override fun onClick() {
        super.onClick()
        val enabled = !DcDimming.isEnabled(this)
        FileUtils.writeLine(DcDimming.NODE, if (enabled) "1" else "0")
        if (enabled) {
            // HBM and DC dimming are mutually exclusive
            Hbm.forceOff(this)
        }
        PreferenceManager.getDefaultSharedPreferences(this)
            .edit().putBoolean(DcDimming.ENABLE_KEY, enabled).apply()
        updateUI(enabled)
    }
}
