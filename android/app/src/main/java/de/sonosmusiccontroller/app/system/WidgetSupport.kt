package de.sonosmusiccontroller.app.system

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import de.sonosmusiccontroller.app.MainActivity
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.ui.format.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections

enum class QuickLaunchKind {
    FAVORITE,
    RADIO,
}

data class QuickLaunchEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: QuickLaunchKind,
)

/**
 * Reine, JVM-testbare Hilfslogik für alle Sonos-Homescreen-Widgets.
 */
object WidgetHelpers {
    const val PROGRESS_MAX = 1000
    val SLEEP_PRESETS_MINUTES = listOf(15, 30, 60)

    fun formatRoomHeader(status: DeviceStatus?, fallbackNoSpeaker: String): String {
        if (status == null) return fallbackNoSpeaker
        val room = status.roomName.takeIf { it.isNotBlank() } ?: fallbackNoSpeaker
        return if (status.mute) {
            "$room • Stumm"
        } else {
            "$room • ${status.volume}%"
        }
    }

    fun formatRoomLine(device: DeviceInfo): String {
        return when {
            !device.online -> "Offline"
            device.mute -> "Stumm"
            else -> "${device.volume}%"
        }
    }

    fun computeProgress(positionSeconds: Int, durationSeconds: Int): Int {
        if (durationSeconds <= 0) return 0
        val ratio = positionSeconds.coerceIn(0, durationSeconds).toDouble() / durationSeconds.toDouble()
        return (ratio * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
    }

    fun formatTrackTimes(positionSeconds: Int, durationSeconds: Int): Pair<String, String> {
        return if (durationSeconds > 0) {
            Formatters.formatDuration(positionSeconds.coerceIn(0, durationSeconds)) to
                Formatters.formatDuration(durationSeconds)
        } else {
            "Live" to ""
        }
    }

    fun formatSleepBadge(sleepTimerSeconds: Int?): String = Formatters.formatSleepTimer(sleepTimerSeconds)

    fun isSleepPresetActive(sleepTimerSeconds: Int?, presetMinutes: Int): Boolean {
        val activeSeconds = sleepTimerSeconds ?: 0
        if (presetMinutes <= 0) return activeSeconds <= 0
        if (activeSeconds <= 0) return false
        val activeMinutes = (activeSeconds + 59) / 60
        return when (presetMinutes) {
            15 -> activeMinutes <= 15
            30 -> activeMinutes in 16..30
            60 -> activeMinutes > 30
            else -> activeMinutes == presetMinutes
        }
    }

    fun buildQuickLaunchEntries(
        favorites: List<FavoriteItem>,
        stations: List<RadioStation>,
        limit: Int = 6,
    ): List<QuickLaunchEntry> {
        if (limit <= 0) return emptyList()
        val seenKeys = mutableSetOf<String>()
        val result = mutableListOf<QuickLaunchEntry>()

        val sortedFavorites = favorites
            .filter { it.playable && it.title.isNotBlank() }
            .sortedByDescending { it.isQuickTile }

        for (fav in sortedFavorites) {
            val key = (fav.uri ?: fav.itemId ?: fav.title).trim().lowercase()
            if (seenKeys.add(key)) {
                val isRadio = fav.kind.equals("radio", ignoreCase = true) ||
                    fav.kind.equals("stream", ignoreCase = true)
                result.add(
                    QuickLaunchEntry(
                        id = fav.id,
                        title = fav.title.trim(),
                        subtitle = fav.subtitle?.trim().orEmpty().ifBlank {
                            if (isRadio) "Radio" else "Favorit"
                        },
                        kind = if (isRadio) QuickLaunchKind.RADIO else QuickLaunchKind.FAVORITE,
                    ),
                )
                if (result.size >= limit) return result
            }
        }

        for (station in stations) {
            if (station.name.isBlank() || station.streamUrl.isBlank()) continue
            val key = station.streamUrl.trim().lowercase()
            if (seenKeys.add(key)) {
                result.add(
                    QuickLaunchEntry(
                        id = station.id,
                        title = station.name.trim(),
                        subtitle = station.genre?.trim().orEmpty().ifBlank { "Radio" },
                        kind = QuickLaunchKind.RADIO,
                    ),
                )
                if (result.size >= limit) return result
            }
        }

        return result
    }

    fun selectDisplayRooms(
        devices: List<DeviceInfo>,
        selectedDeviceId: String,
        limit: Int = 4,
    ): List<DeviceInfo> {
        if (limit <= 0) return emptyList()
        return devices
            .sortedWith(
                compareByDescending<DeviceInfo> { it.id == selectedDeviceId }
                    .thenByDescending { it.online }
                    .thenByDescending { it.isCoordinator }
                    .thenBy { it.name.lowercase() },
            )
            .take(limit)
    }
}

/**
 * Gemeinsame Runtime-Helfer für RemoteViews, PendingIntents, Cover-Caching und Widget-Updates.
 */
object WidgetRuntime {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val ART_CACHE_MAX_ITEMS = 6
    private const val ART_TARGET_PX = 192
    private const val ART_CORNER_RADIUS_PX = 28f

    private val artCache = object : LruCache<String, Bitmap>(ART_CACHE_MAX_ITEMS) {}
    private val inFlightArtUrls: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun openAppPendingIntent(
        context: Context,
        requestCode: Int,
        tabRoute: String? = null,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!tabRoute.isNullOrBlank()) {
                putExtra(FavoriteShortcutManager.EXTRA_TAB, tabRoute)
            }
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun broadcastPendingIntent(
        context: Context,
        receiverClass: Class<*>,
        action: String,
        requestCode: Int,
        configure: (Intent.() -> Unit)? = null,
    ): PendingIntent {
        val intent = Intent(context, receiverClass).apply {
            this.action = action
            configure?.invoke(this)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun getCachedArtwork(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return artCache.get(url)
    }

    fun requestArtworkLoad(
        context: Context,
        okHttpClient: OkHttpClient,
        url: String?,
        onLoaded: () -> Unit,
    ) {
        if (url.isNullOrBlank()) return
        if (artCache.get(url) != null) return
        if (!inFlightArtUrls.add(url)) return

        scope.launch {
            try {
                val bitmap = downloadRoundedBitmap(okHttpClient, url)
                if (bitmap != null) {
                    artCache.put(url, bitmap)
                    onLoaded()
                }
            } finally {
                inFlightArtUrls.remove(url)
            }
        }
    }

    private fun downloadRoundedBitmap(okHttpClient: OkHttpClient, url: String): Bitmap? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return runCatching {
            val request = Request.Builder().url(url).build()
            val bytes = okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.bytes() ?: return null
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > ART_TARGET_PX * 2 ||
                bounds.outHeight / sampleSize > ART_TARGET_PX * 2
            ) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val scaled = Bitmap.createScaledBitmap(raw, ART_TARGET_PX, ART_TARGET_PX, true)
            if (scaled !== raw) raw.recycle()
            roundCorners(scaled, ART_CORNER_RADIUS_PX).also {
                if (it !== scaled) scaled.recycle()
            }
        }.getOrNull()
    }

    private fun roundCorners(source: Bitmap, radiusPx: Float): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val rect = RectF(0f, 0f, source.width.toFloat(), source.height.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
        return output
    }

    fun updateStatusWidgets(context: Context, status: DeviceStatus?) {
        val app = context.applicationContext as? SonosApp
        SonosAppWidgetProvider.updateAll(context, status)
        SonosLargePlayerWidgetProvider.updateAll(context, status)
        SonosMiniWidgetProvider.updateAll(context, status)
        SonosSleepTimerWidgetProvider.updateAll(context, status)
        if (app != null && status != null) {
            SonosQuickLaunchWidgetProvider.updateAll(context)
        }
    }

    fun updateAllWidgets(context: Context, status: DeviceStatus?) {
        updateStatusWidgets(context, status)
        val app = context.applicationContext as? SonosApp
        if (app != null) {
            SonosRoomsWidgetProvider.updateAll(
                context,
                app.repository.devices.value,
                app.repository.currentDeviceId(),
            )
            SonosQuickLaunchWidgetProvider.updateAll(context)
        }
    }
}
