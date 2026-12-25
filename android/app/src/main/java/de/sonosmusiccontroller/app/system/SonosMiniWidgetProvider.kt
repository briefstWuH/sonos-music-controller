package de.sonosmusiccontroller.app.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import kotlinx.coroutines.launch

class SonosMiniWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext as? SonosApp ?: return
        val status = app.repository.activeStatus.value
        val views = buildRemoteViews(context, status)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }

        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                val deviceId = app.repository.currentDeviceId()
                if (deviceId.isNotBlank()) {
                    app.repository.getDeviceStatus(deviceId).onSuccess { fresh ->
                        WidgetRuntime.updateStatusWidgets(context, fresh)
                    }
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
        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                val deviceId = app.repository.currentDeviceId()
                if (deviceId.isBlank()) return@launch
                val status = app.repository.activeStatus.value
                    ?: app.repository.getDeviceStatus(deviceId).getOrNull()
                val result = when (action) {
                    ACTION_PLAY_PAUSE -> if (status?.isPlaying == true) {
                        app.repository.pause(deviceId)
                    } else {
                        app.repository.play(deviceId)
                    }
                    ACTION_MUTE -> app.repository.setMute(deviceId, status?.mute != true)
                    else -> null
                }
                result?.onSuccess { updated ->
                    WidgetRuntime.updateStatusWidgets(context, updated)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "de.sonosmusiccontroller.app.WIDGET_MINI_PLAY_PAUSE"
        const val ACTION_MUTE = "de.sonosmusiccontroller.app.WIDGET_MINI_MUTE"

        private val CONTROL_ACTIONS = setOf(ACTION_PLAY_PAUSE, ACTION_MUTE)

        fun updateAll(context: Context, status: DeviceStatus?) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosMiniWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, status)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(context: Context, status: DeviceStatus?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos_mini)
            val roomLabel = WidgetHelpers.formatRoomHeader(
                status = status,
                fallbackNoSpeaker = context.getString(R.string.widget_no_speaker),
            )
            val title = status?.currentTrack?.title?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_nothing_playing)

            views.setTextViewText(R.id.widget_mini_room, roomLabel)
            views.setTextViewText(R.id.widget_mini_title, title)
            views.setImageViewResource(
                R.id.widget_mini_play_pause,
                if (status?.isPlaying == true) R.drawable.ic_pause_dark else R.drawable.ic_play_dark,
            )
            views.setImageViewResource(
                R.id.widget_mini_mute,
                if (status?.mute == true) R.drawable.ic_volume_off else R.drawable.ic_volume_on,
            )

            val cls = SonosMiniWidgetProvider::class.java
            views.setOnClickPendingIntent(
                R.id.widget_mini_info_container,
                WidgetRuntime.openAppPendingIntent(context, 300),
            )
            views.setOnClickPendingIntent(
                R.id.widget_mini_play_pause,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_PLAY_PAUSE, 301),
            )
            views.setOnClickPendingIntent(
                R.id.widget_mini_mute,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_MUTE, 302),
            )
            return views
        }
    }
}
