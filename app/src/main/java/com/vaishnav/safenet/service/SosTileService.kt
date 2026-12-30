package com.vaishnav.safenet.service

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

/** Quick Settings SOS tile: one tap, no app open needed. Duplicate
 *  taps are absorbed by JourneyService TriggerLogic. */
class SosTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "SafeNet SOS"
            if (Build.VERSION.SDK_INT >= 29) subtitle = "Tap for help"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, JourneyService::class.java).apply {
            action = JourneyService.ACTION_FALL_HELP
            putExtra(JourneyService.EXTRA_TRIGGER, "quick_settings_tile")
        }
        // Starting a foreground service from QS is allowed for the tile
        // tap; JourneyService goes foreground immediately.
        try { ContextCompat.startForegroundService(this, intent) }
        catch (e: Exception) { /* tile state reset below */ }
        qsTile?.apply { state = Tile.STATE_ACTIVE; updateTile() }
    }
}
