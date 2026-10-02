package org.lineageos.settings.dirac

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class DiracTileService : TileService() {
    private lateinit var diracUtils: DiracUtils

    override fun onStartListening() {
        diracUtils = DiracUtils.getInstance(applicationContext)

        qsTile.apply {
            state = if (diracUtils.isDiracEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
        super.onStartListening()
    }

    override fun onClick() {
        val enable = !diracUtils.isDiracEnabled
        diracUtils.setEnabled(enable)
        qsTile.apply {
            state = if (enable) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
        super.onClick()
    }
}
