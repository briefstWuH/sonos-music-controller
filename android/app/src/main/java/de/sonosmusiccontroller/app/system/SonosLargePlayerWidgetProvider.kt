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

class SonosLargePlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val app = context.applicationContext as? SonosApp ?: return
        val status = app.repository.activeStatus.value
        val views = buildRemoteViews(context, status)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
        maybeLoadArtwork(context, app, status)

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
                    ACTION_PREV -> app.repository.previous(deviceId)
                    ACTION_NEXT -> app.repository.next(deviceId)
                    ACTION_VOL_DOWN -> app.repository.stepVolume(deviceId, -3)
                    ACTION_VOL_UP -> app.repository.stepVolume(deviceId, 3)
                    ACTION_MUTE -> app.repository.setMute(deviceId, status?.mute != true)
                    ACTION_REFRESH -> app.repository.getDeviceStatus(deviceId)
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
        const val ACTION_PLAY_PAUSE = "de.sonosmusiccontroller.app.WIDGET_LARGE_PLAY_PAUSE"
        const val ACTION_PREV = "de.sonosmusiccontroller.app.WIDGET_LARGE_PREV"
        const val ACTION_NEXT = "de.sonosmusiccontroller.app.WIDGET_LARGE_NEXT"
        const val ACTION_VOL_DOWN = "de.sonosmusiccontroller.app.WIDGET_LARGE_VOL_DOWN"
        const val ACTION_VOL_UP = "de.sonosmusiccontroller.app.WIDGET_LARGE_VOL_UP"
        const val ACTION_MUTE = "de.sonosmusiccontroller.app.WIDGET_LARGE_MUTE"
        const val ACTION_REFRESH = "de.sonosmusiccontroller.app.WIDGET_LARGE_REFRESH"

        private val CONTROL_ACTIONS = setOf(
            ACTION_PLAY_PAUSE,
            ACTION_PREV,
            ACTION_NEXT,
            ACTION_VOL_DOWN,
            ACTION_VOL_UP,
            ACTION_MUTE,
            ACTION_REFRESH,
        )

        fun updateAll(context: Context, status: DeviceStatus?) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosLargePlayerWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, status)
            ids.forEach { manager.updateAppWidget(it, views) }
            val app = context.applicationContext as? SonosApp ?: return
            maybeLoadArtwork(context, app, status)
        }

        private fun maybeLoadArtwork(context: Context, app: SonosApp, status: DeviceStatus?) {
            val url = status?.currentTrack?.albumArtUrl ?: return
            if (WidgetRuntime.getCachedArtwork(url) != null) return
            WidgetRuntime.requestArtworkLoad(context, app.okHttpClient, url) {
                val latest = app.repository.activeStatus.value ?: status
                updateAll(context.applicationContext, latest)
            }
        }

        private fun buildRemoteViews(context: Context, status: DeviceStatus?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos_large)
            val roomLabel = WidgetHelpers.formatRoomHeader(
                status = status,
                fallbackNoSpeaker = context.getString(R.string.widget_no_speaker),
            )
            val track = status?.currentTrack
            val title = track?.title?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_nothing_playing)
            val artist = listOfNotNull(
                track?.artist?.takeIf { it.isNotBlank() },
                track?.album?.takeIf { it.isNotBlank() },
            ).joinToString(" • ")

            val pos = track?.positionSeconds ?: 0
            val dur = track?.durationSeconds ?: 0
            val (posLabel, durLabel) = if (track != null) {
                WidgetHelpers.formatTrackTimes(pos, dur)
            } else {
                "" to ""
            }
            val sleepBadge = status?.sleepTimerSeconds?.takeIf { it > 0 }?.let {
                " • ☾ ${WidgetHelpers.formatSleepBadge(it)}"
            }.orEmpty()

            views.setTextViewText(R.id.widget_large_room, roomLabel + sleepBadge)
            views.setTextViewText(R.id.widget_large_title, title)
            views.setTextViewText(R.id.widget_large_artist, artist)
            views.setTextViewText(R.id.widget_large_pos, posLabel)
            views.setTextViewText(R.id.widget_large_dur, durLabel)
            views.setProgressBar(
                R.id.widget_large_progress,
                WidgetHelpers.PROGRESS_MAX,
                WidgetHelpers.computeProgress(pos, dur),
                false,
            )

            val artBitmap = WidgetRuntime.getCachedArtwork(track?.albumArtUrl)
            if (artBitmap != null) {
                views.setImageViewBitmap(R.id.widget_large_art, artBitmap)
            } else {
                views.setImageViewResource(R.id.widget_large_art, R.drawable.ic_music_note)
            }

            views.setImageViewResource(
                R.id.widget_large_play_pause,
                if (status?.isPlaying == true) R.drawable.ic_pause_dark else R.drawable.ic_play_dark,
            )
            views.setImageViewResource(
                R.id.widget_large_mute,
                if (status?.mute == true) R.drawable.ic_volume_off else R.drawable.ic_volume_on,
            )

            val openApp = WidgetRuntime.openAppPendingIntent(context, 200)
            val cls = SonosLargePlayerWidgetProvider::class.java
            views.setOnClickPendingIntent(R.id.widget_large_art, openApp)
            views.setOnClickPendingIntent(R.id.widget_large_info_container, openApp)
            views.setOnClickPendingIntent(
                R.id.widget_large_play_pause,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_PLAY_PAUSE, 201),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_prev,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_PREV, 202),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_next,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_NEXT, 203),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_vol_down,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_VOL_DOWN, 204),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_vol_up,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_VOL_UP, 205),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_mute,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_MUTE, 206),
            )
            views.setOnClickPendingIntent(
                R.id.widget_large_refresh,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_REFRESH, 207),
            )
            return views
        }
    }
}
