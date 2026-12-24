package de.sonosmusiccontroller.app.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import de.sonosmusiccontroller.app.MainActivity
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SonosAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext as? SonosApp ?: return
        val status = app.repository.activeStatus.value
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context, status))
        }
        val pendingResult = goAsync()
        scope.launch {
            try {
                val deviceId = app.repository.currentDeviceId()
                if (deviceId.isNotBlank()) {
                    app.repository.getDeviceStatus(deviceId).onSuccess { fresh ->
                        updateAll(context, fresh)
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
        scope.launch {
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
                    ACTION_NEXT -> app.repository.next(deviceId)
                    ACTION_VOL_DOWN -> app.repository.stepVolume(deviceId, -3)
                    ACTION_VOL_UP -> app.repository.stepVolume(deviceId, 3)
                    else -> null
                }
                result?.onSuccess { updated ->
                    updateAll(context, updated)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "de.sonosmusiccontroller.app.WIDGET_PLAY_PAUSE"
        const val ACTION_NEXT = "de.sonosmusiccontroller.app.WIDGET_NEXT"
        const val ACTION_VOL_DOWN = "de.sonosmusiccontroller.app.WIDGET_VOL_DOWN"
        const val ACTION_VOL_UP = "de.sonosmusiccontroller.app.WIDGET_VOL_UP"

        private val CONTROL_ACTIONS = setOf(ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_VOL_DOWN, ACTION_VOL_UP)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateAll(context: Context, status: DeviceStatus?) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosAppWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, status)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(context: Context, status: DeviceStatus?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos)
            val room = status?.roomName?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_no_speaker)
            val title = status?.currentTrack?.title?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_nothing_playing)
            val artist = status?.currentTrack?.artist.orEmpty()
            val roomLabel = if (status != null) "$room • ${status.volume}%" else room

            views.setTextViewText(R.id.widget_room, roomLabel)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_artist, artist)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (status?.isPlaying == true) R.drawable.ic_pause else R.drawable.ic_play,
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_info_container, openAppPending)
            views.setOnClickPendingIntent(R.id.widget_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, 101))
            views.setOnClickPendingIntent(R.id.widget_next, actionPendingIntent(context, ACTION_NEXT, 102))
            views.setOnClickPendingIntent(R.id.widget_vol_down, actionPendingIntent(context, ACTION_VOL_DOWN, 103))
            views.setOnClickPendingIntent(R.id.widget_vol_up, actionPendingIntent(context, ACTION_VOL_UP, 104))
            return views
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, SonosAppWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
