/*
 * Copyright (C) 2026 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package org.lineageos.settings.sound

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class SoundTileService : TileService() {
    private fun update() {
        qsTile?.apply {
            state = if (SoundPrefs.isEnabled(this@SoundTileService)) {
                Tile.STATE_ACTIVE
            } else {
                Tile.STATE_INACTIVE
            }
            updateTile()
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        SoundEngine.setEnabled(this, !SoundPrefs.isEnabled(this))
        update()
    }
}
