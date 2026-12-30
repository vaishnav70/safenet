package com.vaishnav.safenet.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vaishnav.safenet.SafeNetApp
import com.vaishnav.safenet.domain.IncidentLevel
import com.vaishnav.safenet.domain.SosCoordinatorLogic

/** Quick Settings SOS tile: one tap through the same takeover/dispatch
 *  coordinator as every other trigger. Honest failure: if the service
 *  cannot start, tile goes inactive and says no alert was sent. */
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
        val ok = JourneyService.startSos(
            this, "quick_settings_tile", IncidentLevel.L3,
            "Help requested from Quick Settings tile. Iris is taking over.")
        if (ok) {
            qsTile?.apply {
                state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= 29) subtitle = "SOS started"
                updateTile()
            }
        } else {
            runCatching {
                (application as SafeNetApp).localStore.lastAutoTrigger =
                    SosCoordinatorLogic.tileFailureLine()
            }
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= 29) subtitle = "Failed - open SafeNet"
                updateTile()
            }
        }
    }
}
