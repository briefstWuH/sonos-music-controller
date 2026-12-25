package de.sonosmusiccontroller.app.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import kotlinx.coroutines.launch

class SonosRoomsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext as? SonosApp ?: return
        val views = buildRemoteViews(
            context = context,
            devices = app.repository.devices.value,
            selectedDeviceId = app.repository.currentDeviceId(),
            activePlayingDeviceId = app.repository.activeStatus.value?.takeIf { it.isPlaying }?.deviceId,
        )
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }

        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                app.repository.getDevices().onSuccess { list ->
                    updateAll(context, list.devices, app.repository.currentDeviceId())
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in CONTROL_ACTIONS) return
        val app = context.applicationContext as? SonosApp ?: return
        val targetDeviceId = intent.getStringExtra(EXTRA_DEVICE_ID).orEmpty()

        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                when (action) {
                    ACTION_REFRESH -> {
                        app.repository.getDevices().onSuccess { list ->
                            updateAll(context, list.devices, app.repository.currentDeviceId())
                        }
                    }
                    ACTION_SELECT_ROOM -> {
                        if (targetDeviceId.isBlank()) return@launch
                        app.repository.selectDevice(targetDeviceId)
                        val status = app.repository.getDeviceStatus(targetDeviceId).getOrNull()
                        WidgetRuntime.updateStatusWidgets(context, status)
                        updateAll(context, app.repository.devices.value, targetDeviceId)
                    }
                    ACTION_TOGGLE_PLAY -> {
                        if (targetDeviceId.isBlank()) return@launch
                        val current = app.repository.getDeviceStatus(targetDeviceId).getOrNull()
                        val updated = if (current?.isPlaying == true) {
                            app.repository.pause(targetDeviceId).getOrNull()
                        } else {
                            app.repository.play(targetDeviceId).getOrNull()
                        }
                        if (targetDeviceId == app.repository.currentDeviceId() && updated != null) {
                            WidgetRuntime.updateStatusWidgets(context, updated)
                        }
                        updateAll(context, app.repository.devices.value, app.repository.currentDeviceId())
                    }
                    ACTION_TOGGLE_MUTE -> {
                        if (targetDeviceId.isBlank()) return@launch
                        val knownMute = app.repository.devices.value
                            .firstOrNull { it.id == targetDeviceId }?.mute
                            ?: app.repository.getDeviceStatus(targetDeviceId).getOrNull()?.mute
                            ?: false
                        val updated = app.repository.setMute(targetDeviceId, !knownMute).getOrNull()
                        app.repository.getDevices().onSuccess { list ->
                            updateAll(context, list.devices, app.repository.currentDeviceId())
                        }
                        if (targetDeviceId == app.repository.currentDeviceId() && updated != null) {
                            WidgetRuntime.updateStatusWidgets(context, updated)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SELECT_ROOM = "de.sonosmusiccontroller.app.WIDGET_ROOMS_SELECT"
        const val ACTION_TOGGLE_PLAY = "de.sonosmusiccontroller.app.WIDGET_ROOMS_PLAY"
        const val ACTION_TOGGLE_MUTE = "de.sonosmusiccontroller.app.WIDGET_ROOMS_MUTE"
        const val ACTION_REFRESH = "de.sonosmusiccontroller.app.WIDGET_ROOMS_REFRESH"

        private const val EXTRA_DEVICE_ID = "extra_room_device_id"
        private val CONTROL_ACTIONS = setOf(
            ACTION_SELECT_ROOM,
            ACTION_TOGGLE_PLAY,
            ACTION_TOGGLE_MUTE,
            ACTION_REFRESH,
        )

        private data class RoomRowViews(
            val rowId: Int,
            val selectId: Int,
            val dotId: Int,
            val nameId: Int,
            val volId: Int,
            val muteId: Int,
            val playId: Int,
        )

        private val ROWS = listOf(
            RoomRowViews(
                R.id.widget_room_row_0,
                R.id.widget_room_select_0,
                R.id.widget_room_dot_0,
                R.id.widget_room_name_0,
                R.id.widget_room_vol_0,
                R.id.widget_room_mute_0,
                R.id.widget_room_play_0,
            ),
            RoomRowViews(
                R.id.widget_room_row_1,
                R.id.widget_room_select_1,
                R.id.widget_room_dot_1,
                R.id.widget_room_name_1,
                R.id.widget_room_vol_1,
                R.id.widget_room_mute_1,
                R.id.widget_room_play_1,
            ),
            RoomRowViews(
                R.id.widget_room_row_2,
                R.id.widget_room_select_2,
                R.id.widget_room_dot_2,
                R.id.widget_room_name_2,
                R.id.widget_room_vol_2,
                R.id.widget_room_mute_2,
                R.id.widget_room_play_2,
            ),
            RoomRowViews(
                R.id.widget_room_row_3,
                R.id.widget_room_select_3,
                R.id.widget_room_dot_3,
                R.id.widget_room_name_3,
                R.id.widget_room_vol_3,
                R.id.widget_room_mute_3,
                R.id.widget_room_play_3,
            ),
        )

        fun updateAll(
            context: Context,
            devices: List<DeviceInfo>,
            selectedDeviceId: String,
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosRoomsWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val app = context.applicationContext as? SonosApp
            val playingId = app?.repository?.activeStatus?.value?.takeIf { it.isPlaying }?.deviceId
            val views = buildRemoteViews(context, devices, selectedDeviceId, playingId)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(
            context: Context,
            devices: List<DeviceInfo>,
            selectedDeviceId: String,
            activePlayingDeviceId: String?,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos_rooms)
            val cls = SonosRoomsWidgetProvider::class.java
            val onlineCount = devices.count { it.online }
            val summary = if (devices.isEmpty()) {
                ""
            } else {
                "$onlineCount / ${devices.size} online"
            }
            views.setTextViewText(R.id.widget_rooms_summary, summary)
            views.setOnClickPendingIntent(
                R.id.widget_rooms_refresh,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_REFRESH, 500),
            )

            val displayed = WidgetHelpers.selectDisplayRooms(devices, selectedDeviceId, limit = ROWS.size)
            if (displayed.isEmpty()) {
                views.setViewVisibility(R.id.widget_rooms_empty, View.VISIBLE)
                ROWS.forEach { views.setViewVisibility(it.rowId, View.GONE) }
                views.setOnClickPendingIntent(
                    R.id.widget_rooms_empty,
                    WidgetRuntime.openAppPendingIntent(context, 501, tabRoute = "devices"),
                )
                return views
            }

            views.setViewVisibility(R.id.widget_rooms_empty, View.GONE)
            ROWS.forEachIndexed { index, row ->
                val device = displayed.getOrNull(index)
                if (device == null) {
                    views.setViewVisibility(row.rowId, View.GONE)
                } else {
                    views.setViewVisibility(row.rowId, View.VISIBLE)
                    val isSelected = device.id == selectedDeviceId
                    val isPlaying = device.id == activePlayingDeviceId
                    views.setImageViewResource(
                        row.dotId,
                        when {
                            isSelected -> R.drawable.widget_dot_active
                            device.online -> R.drawable.widget_dot_online
                            else -> R.drawable.widget_dot_inactive
                        },
                    )
                    views.setTextViewText(row.nameId, device.name)
                    views.setTextViewText(row.volId, WidgetHelpers.formatRoomLine(device))
                    views.setImageViewResource(
                        row.muteId,
                        if (device.mute) R.drawable.ic_volume_off else R.drawable.ic_volume_on,
                    )
                    views.setImageViewResource(
                        row.playId,
                        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                    )
                    views.setOnClickPendingIntent(
                        row.selectId,
                        WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_SELECT_ROOM, 510 + index) {
                            putExtra(EXTRA_DEVICE_ID, device.id)
                        },
                    )
                    views.setOnClickPendingIntent(
                        row.muteId,
                        WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_TOGGLE_MUTE, 520 + index) {
                            putExtra(EXTRA_DEVICE_ID, device.id)
                        },
                    )
                    views.setOnClickPendingIntent(
                        row.playId,
                        WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_TOGGLE_PLAY, 530 + index) {
                            putExtra(EXTRA_DEVICE_ID, device.id)
                        },
                    )
                }
            }
            return views
        }
    }
}
