package de.sonosmusiccontroller.app.system

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import kotlinx.coroutines.launch

class SonosSleepTimerWidgetProvider : AppWidgetProvider() {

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
        if (intent.action != ACTION_SET_SLEEP) return
        val app = context.applicationContext as? SonosApp ?: return
        val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)

        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                val deviceId = app.repository.currentDeviceId()
                if (deviceId.isBlank()) return@launch
                val seconds = if (minutes > 0) minutes * 60 else null
                app.repository.setSleepTimer(deviceId, seconds).onSuccess { updated ->
                    WidgetRuntime.updateStatusWidgets(context, updated)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SET_SLEEP = "de.sonosmusiccontroller.app.WIDGET_SET_SLEEP"
        private const val EXTRA_MINUTES = "extra_sleep_minutes"

        private val COLOR_TEXT_ACTIVE = Color.parseColor("#0F172A")
        private val COLOR_TEXT_INACTIVE = Color.parseColor("#FFFFFF")
        private val COLOR_BADGE_ACTIVE = Color.parseColor("#FBBF24")
        private val COLOR_BADGE_INACTIVE = Color.parseColor("#94A3B8")

        fun updateAll(context: Context, status: DeviceStatus?) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosSleepTimerWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, status)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(context: Context, status: DeviceStatus?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos_sleep)
            val roomSuffix = status?.roomName?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
            views.setTextViewText(
                R.id.widget_sleep_room,
                context.getString(R.string.widget_sleep_title) + roomSuffix,
            )

            val sleepSeconds = status?.sleepTimerSeconds
            val badgeActive = (sleepSeconds ?: 0) > 0
            views.setTextViewText(R.id.widget_sleep_badge, WidgetHelpers.formatSleepBadge(sleepSeconds))
            views.setTextColor(
                R.id.widget_sleep_badge,
                if (badgeActive) COLOR_BADGE_ACTIVE else COLOR_BADGE_INACTIVE,
            )

            val buttons = listOf(
                R.id.widget_sleep_15 to 15,
                R.id.widget_sleep_30 to 30,
                R.id.widget_sleep_60 to 60,
                R.id.widget_sleep_off to 0,
            )
            val cls = SonosSleepTimerWidgetProvider::class.java
            views.setOnClickPendingIntent(
                R.id.widget_sleep_header,
                WidgetRuntime.openAppPendingIntent(context, 600),
            )
            buttons.forEachIndexed { index, (viewId, minutes) ->
                val isActive = WidgetHelpers.isSleepPresetActive(sleepSeconds, minutes)
                views.setInt(
                    viewId,
                    "setBackgroundResource",
                    if (isActive) R.drawable.widget_pill_active else R.drawable.widget_pill_background,
                )
                views.setTextColor(viewId, if (isActive) COLOR_TEXT_ACTIVE else COLOR_TEXT_INACTIVE)
                views.setOnClickPendingIntent(
                    viewId,
                    WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_SET_SLEEP, 601 + index) {
                        putExtra(EXTRA_MINUTES, minutes)
                    },
                )
            }
            return views
        }
    }
}
