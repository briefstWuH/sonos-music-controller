package de.sonosmusiccontroller.app.ui.format

import java.util.Locale
import kotlin.math.abs

object Formatters {

    fun formatDuration(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val hours = safe / 3600
        val minutes = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, secs)
        }
    }

    fun formatRemaining(remainingSeconds: Int): String {
        val safe = remainingSeconds.coerceAtLeast(0)
        return "-${formatDuration(safe)}"
    }

    fun formatBalance(balance: Int): String {
        return when {
            balance == 0 -> "Mitte"
            balance < 0 -> "L ${abs(balance)}"
            else -> "R $balance"
        }
    }

    fun formatSleepTimer(seconds: Int?): String {
        if (seconds == null || seconds <= 0) return "Aus"
        val minutes = (seconds + 59) / 60
        return if (minutes >= 60) {
            val h = minutes / 60
            val m = minutes % 60
            if (m == 0) "${h} Std." else "${h} Std. ${m} Min."
        } else {
            "${minutes} Min."
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.GERMANY, "%.0f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.GERMANY, "%.1f MB", mb)
    }

    fun sourceLabel(source: String?): String {
        return when (source?.lowercase(Locale.ROOT)) {
            "amazon", "amazon_music" -> "Amazon Music"
            "spotify" -> "Spotify"
            "radio", "tunein" -> "Radio"
            "sonos", "queue" -> "Sonos"
            "local_library", "nas" -> "Musikbibliothek"
            "line_in", "tv" -> "Eingang / TV"
            null, "" -> "Wiedergabe"
            else -> source.replace('_', ' ')
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.GERMANY) else it.toString() }
        }
    }

    fun categoryLabel(category: String): String {
        return when (category.lowercase(Locale.ROOT)) {
            "all" -> "Alle"
            "tracks", "track", "songs", "song" -> "Titel"
            "albums", "album" -> "Alben"
            "playlists", "playlist" -> "Playlists"
            "artists", "artist" -> "Interpreten"
            "podcasts", "podcast", "shows" -> "Podcasts"
            "episodes", "episode" -> "Episoden"
            "stations", "station" -> "Sender"
            else -> category.replace('_', ' ')
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.GERMANY) else it.toString() }
        }
    }

    fun itemTypeLabel(itemType: String?): String {
        return when (itemType?.lowercase(Locale.ROOT)) {
            "track" -> "Titel"
            "album" -> "Album"
            "playlist" -> "Playlist"
            "artist" -> "Interpret"
            "podcast" -> "Podcast"
            "episode" -> "Episode"
            "container" -> "Sammlung"
            "stream" -> "Stream"
            else -> "Eintrag"
        }
    }

    fun formatAlarmRecurrence(recurrence: String?): String {
        val raw = recurrence?.trim().orEmpty()
        if (raw.isEmpty()) return "—"
        val upper = raw.uppercase(Locale.ROOT)
        return when {
            upper == "ONCE" -> "Einmalig"
            upper == "DAILY" -> "Täglich"
            upper == "WEEKDAYS" -> "Werktags"
            upper == "WEEKENDS" -> "Wochenende"
            upper.startsWith("ON_") -> {
                val days = upper.removePrefix("ON_")
                    .mapNotNull { digit ->
                        when (digit) {
                            '0' -> "So"
                            '1' -> "Mo"
                            '2' -> "Di"
                            '3' -> "Mi"
                            '4' -> "Do"
                            '5' -> "Fr"
                            '6' -> "Sa"
                            else -> null
                        }
                    }
                    .distinct()
                if (days.isNotEmpty()) days.joinToString(", ") else raw
            }
            else -> raw
        }
    }

    fun formatAlarmTime(hhMmSs: String?): String {
        val raw = hhMmSs?.trim().orEmpty()
        if (raw.isEmpty()) return "—"
        val parts = raw.split(":")
        return if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "${parts[0]}:${parts[1]}"
        } else {
            raw
        }
    }

    fun formatBitrate(codec: String?, bitrate: Int): String {
        val cleanCodec = codec?.trim()?.uppercase(Locale.ROOT)?.ifBlank { null }
        val bitrateLabel = if (bitrate > 0) "$bitrate kbit/s" else null
        return when {
            cleanCodec != null && bitrateLabel != null -> "$cleanCodec • $bitrateLabel"
            cleanCodec != null -> cleanCodec
            bitrateLabel != null -> bitrateLabel
            else -> ""
        }
    }
}
