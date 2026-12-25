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
import kotlinx.coroutines.launch

class SonosQuickLaunchWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = buildRemoteViews(context)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == ACTION_REFRESH) {
            updateAll(context)
            return
        }
        if (action != ACTION_PLAY_ENTRY) return
        val app = context.applicationContext as? SonosApp ?: return
        val entryId = intent.getStringExtra(EXTRA_ENTRY_ID) ?: return
        val entrySource = intent.getStringExtra(EXTRA_ENTRY_SOURCE) ?: SOURCE_FAVORITE

        val pendingResult = goAsync()
        WidgetRuntime.scope.launch {
            try {
                val deviceId = app.repository.currentDeviceId()
                if (deviceId.isBlank()) return@launch
                val playResult = if (entrySource == SOURCE_RADIO) {
                    val station = app.repository.getRadioStations().firstOrNull { it.id == entryId }
                        ?: return@launch
                    app.repository.playRadio(deviceId, station.streamUrl, station.name, station.id)
                } else {
                    val favorite = app.repository.getCustomFavorites().firstOrNull { it.id == entryId }
                        ?: return@launch
                    app.repository.playFavorite(deviceId, favorite)
                }
                playResult.onSuccess { result ->
                    result.status?.let { WidgetRuntime.updateStatusWidgets(context, it) }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_ENTRY = "de.sonosmusiccontroller.app.WIDGET_QUICK_PLAY"
        const val ACTION_REFRESH = "de.sonosmusiccontroller.app.WIDGET_QUICK_REFRESH"

        private const val EXTRA_ENTRY_ID = "extra_quick_entry_id"
        private const val EXTRA_ENTRY_SOURCE = "extra_quick_entry_source"
        private const val SOURCE_FAVORITE = "favorite"
        private const val SOURCE_RADIO = "radio"

        private data class SlotViews(
            val containerId: Int,
            val iconId: Int,
            val textId: Int,
        )

        private val SLOTS = listOf(
            SlotViews(R.id.widget_quick_slot_0, R.id.widget_quick_icon_0, R.id.widget_quick_text_0),
            SlotViews(R.id.widget_quick_slot_1, R.id.widget_quick_icon_1, R.id.widget_quick_text_1),
            SlotViews(R.id.widget_quick_slot_2, R.id.widget_quick_icon_2, R.id.widget_quick_text_2),
            SlotViews(R.id.widget_quick_slot_3, R.id.widget_quick_icon_3, R.id.widget_quick_text_3),
            SlotViews(R.id.widget_quick_slot_4, R.id.widget_quick_icon_4, R.id.widget_quick_text_4),
            SlotViews(R.id.widget_quick_slot_5, R.id.widget_quick_icon_5, R.id.widget_quick_text_5),
        )

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SonosQuickLaunchWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_sonos_quick)
            val app = context.applicationContext as? SonosApp
            val status = app?.repository?.activeStatus?.value
            val roomText = status?.roomName?.takeIf { it.isNotBlank() }
                ?: app?.repository?.devices?.value?.firstOrNull { it.id == app.repository.currentDeviceId() }?.name
                ?: context.getString(R.string.widget_no_speaker)
            views.setTextViewText(R.id.widget_quick_room, roomText)

            val favorites = app?.repository?.getCustomFavorites().orEmpty()
            val stations = app?.repository?.getRadioStations().orEmpty()
            val favoriteIds = favorites.mapTo(mutableSetOf()) { it.id }
            val entries = WidgetHelpers.buildQuickLaunchEntries(favorites, stations, limit = SLOTS.size)

            val cls = SonosQuickLaunchWidgetProvider::class.java
            views.setOnClickPendingIntent(
                R.id.widget_quick_header,
                WidgetRuntime.openAppPendingIntent(context, 400, tabRoute = "library"),
            )
            views.setOnClickPendingIntent(
                R.id.widget_quick_refresh,
                WidgetRuntime.broadcastPendingIntent(context, cls, ACTION_REFRESH, 401),
            )

            if (entries.isEmpty()) {
                views.setViewVisibility(R.id.widget_quick_empty, View.VISIBLE)
                views.setViewVisibility(R.id.widget_quick_row_1, View.GONE)
                views.setViewVisibility(R.id.widget_quick_row_2, View.GONE)
                views.setOnClickPendingIntent(
                    R.id.widget_quick_empty,
                    WidgetRuntime.openAppPendingIntent(context, 402, tabRoute = "library"),
                )
                return views
            }

            views.setViewVisibility(R.id.widget_quick_empty, View.GONE)
            views.setViewVisibility(R.id.widget_quick_row_1, View.VISIBLE)
            views.setViewVisibility(R.id.widget_quick_row_2, if (entries.size > 3) View.VISIBLE else View.GONE)

            SLOTS.forEachIndexed { index, slot ->
                val entry = entries.getOrNull(index)
                if (entry == null) {
                    views.setViewVisibility(slot.containerId, View.INVISIBLE)
                } else {
                    views.setViewVisibility(slot.containerId, View.VISIBLE)
                    views.setTextViewText(slot.textId, entry.title)
                    views.setImageViewResource(
                        slot.iconId,
                        if (entry.kind == QuickLaunchKind.RADIO) R.drawable.ic_radio else R.drawable.ic_favorite,
                    )
                    val source = if (entry.id in favoriteIds) SOURCE_FAVORITE else SOURCE_RADIO
                    views.setOnClickPendingIntent(
                        slot.containerId,
                        WidgetRuntime.broadcastPendingIntent(
                            context = context,
                            receiverClass = cls,
                            action = ACTION_PLAY_ENTRY,
                            requestCode = 410 + index,
                        ) {
                            putExtra(EXTRA_ENTRY_ID, entry.id)
                            putExtra(EXTRA_ENTRY_SOURCE, source)
                        },
                    )
                }
            }
            return views
        }
    }
}
