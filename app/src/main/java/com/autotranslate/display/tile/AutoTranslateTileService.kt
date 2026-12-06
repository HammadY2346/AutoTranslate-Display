package com.autotranslate.display.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.autotranslate.display.data.PrefsManager

/**
 * Quick Settings Tile to toggle live screen translation on/off from anywhere.
 */
class AutoTranslateTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = PrefsManager(this)
        prefs.isEnabled = !prefs.isEnabled
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val enabled = PrefsManager(this).isEnabled
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (enabled) "AutoTranslate: ON" else "AutoTranslate: OFF"
        tile.updateTile()
    }
}
