package com.poco.opthelper.next.core.receivers

import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.poco.opthelper.next.R
import com.poco.opthelper.next.core.root.RootSession
import com.poco.opthelper.next.core.switchboard.SwitchboardController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NightDozeTileService : TileService() {
    companion object {
        const val MSG_ON = "Night Doze ON — deep idle forced (lock screen for best results)"
        const val MSG_OFF = "Night Doze OFF — device back to normal"
        const val MSG_FAIL = "Night Doze failed (root?)"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val controller = SwitchboardController(RootSession)
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val state = controller.readState()
            val active = state.forceIdle == true
            applyTile(active)
        }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val before = controller.readState()
            val currentlyForced = before.forceIdle ?: (qsTile?.state == Tile.STATE_ACTIVE)
            val ok = controller.setNightDoze(!currentlyForced)
            val after = controller.readState()
            if (ok) {
                val nowForced = after.forceIdle ?: !currentlyForced
                applyTile(nowForced)
                showToast(if (nowForced) MSG_ON else MSG_OFF)
            } else {
                applyTile(after.forceIdle == true)
                showToast(MSG_FAIL)
            }
        }
    }

    private fun applyTile(active: Boolean) {
        qsTile?.let { tile ->
            tile.icon = Icon.createWithResource(this@NightDozeTileService, R.drawable.ic_night_doze_moon)
            tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.label = "Night Doze"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                tile.subtitle = if (active) "Forced idle" else "Off"
            }
            tile.updateTile()
        }
    }

    private fun showToast(msg: String) {
        mainHandler.post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }
}
