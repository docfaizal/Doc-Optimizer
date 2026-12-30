package com.poco.opthelper.next.core.receivers

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.poco.opthelper.next.R
import com.poco.opthelper.next.core.root.RootSession
import com.poco.opthelper.next.core.switchboard.SwitchboardController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NightDozeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val controller = SwitchboardController(RootSession)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val state = controller.readState()
            val active = state.forceIdle == true || state.dozeState.contains("IDLE", ignoreCase = true)
            qsTile?.let { tile ->
                tile.icon = Icon.createWithResource(this@NightDozeTileService, R.drawable.ic_night_doze_moon)
                tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.label = if (active) "Night Doze ON" else "Night Doze"
                tile.updateTile()
            }
        }
    }

    override fun onClick() {
        super.onClick()
        val currentlyActive = qsTile?.state == Tile.STATE_ACTIVE
        scope.launch {
            controller.setNightDoze(!currentlyActive)
            qsTile?.let { tile ->
                val next = !currentlyActive
                tile.icon = Icon.createWithResource(this@NightDozeTileService, R.drawable.ic_night_doze_moon)
                tile.state = if (next) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.label = if (next) "Night Doze ON" else "Night Doze"
                tile.updateTile()
            }
        }
    }
}
