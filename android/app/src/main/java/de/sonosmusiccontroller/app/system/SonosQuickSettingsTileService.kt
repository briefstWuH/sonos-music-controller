package de.sonosmusiccontroller.app.system

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.sonosmusiccontroller.app.SonosApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SonosQuickSettingsTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? SonosApp ?: return
        scope.launch {
            val deviceId = app.repository.currentDeviceId()
            if (deviceId.isBlank()) {
                updateTileUi(room = "Sonos", playing = false, hasDevice = false)
                return@launch
            }
            val current = app.repository.activeStatus.value
                ?: app.repository.getDeviceStatus(deviceId).getOrNull()
            val result = if (current?.isPlaying == true) {
                app.repository.pause(deviceId)
            } else {
                app.repository.play(deviceId)
            }
            result.onSuccess { status ->
                updateTileUi(
                    room = status.roomName.ifBlank { "Sonos" },
                    playing = status.isPlaying,
                    hasDevice = true,
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshTile() {
        val app = application as? SonosApp ?: return
        val status = app.repository.activeStatus.value
        if (status != null) {
            updateTileUi(
                room = status.roomName.ifBlank { "Sonos" },
                playing = status.isPlaying,
                hasDevice = true,
            )
        }
        scope.launch {
            val deviceId = app.repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                app.repository.getDeviceStatus(deviceId).onSuccess { fresh ->
                    updateTileUi(
                        room = fresh.roomName.ifBlank { "Sonos" },
                        playing = fresh.isPlaying,
                        hasDevice = true,
                    )
                }
            }
        }
    }

    private fun updateTileUi(room: String, playing: Boolean, hasDevice: Boolean) {
        val tile = qsTile ?: return
        tile.label = room
        tile.state = when {
            !hasDevice -> Tile.STATE_UNAVAILABLE
            playing -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !hasDevice -> "Kein Lautsprecher"
                playing -> "Läuft • Pause"
                else -> "Pausiert • Start"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context,
                    ComponentName(context, SonosQuickSettingsTileService::class.java),
                )
            }
        }
    }
}
