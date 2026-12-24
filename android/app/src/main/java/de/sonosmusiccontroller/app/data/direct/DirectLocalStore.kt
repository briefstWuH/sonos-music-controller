package de.sonosmusiccontroller.app.data.direct

import android.content.Context
import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.ConfiguredSpeaker
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

/**
 * Lokaler App-Speicher (SharedPreferences + JSON) fuer konfigurierte Sonos-Lautsprecher,
 * eigene Favoriten, Radiosender, Verlauf (max. 50) und lokal gespeicherte Playlists.
 */
class DirectLocalStore(
    context: Context,
    private val json: Json = NetworkClientFactory.json,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Configured Speakers
    fun getConfiguredSpeakers(): List<ConfiguredSpeaker> =
        readList(KEY_SPEAKERS, ConfiguredSpeaker.serializer())

    fun upsertSpeaker(speaker: ConfiguredSpeaker): List<ConfiguredSpeaker> {
        val normalizedIp = UrlUtils.normalizeIpAddress(speaker.ipAddress)
        val clean = speaker.copy(
            ipAddress = normalizedIp,
            customName = speaker.customName?.trim()?.ifBlank { null },
        )
        val current = getConfiguredSpeakers().toMutableList()
        val idx = current.indexOfFirst { it.ipAddress == normalizedIp }
        if (idx >= 0) {
            val prev = current[idx]
            current[idx] = clean.copy(
                cachedUid = clean.cachedUid ?: prev.cachedUid,
                cachedRoomName = clean.cachedRoomName ?: prev.cachedRoomName,
                cachedModel = clean.cachedModel ?: prev.cachedModel,
            )
        } else {
            current.add(clean)
        }
        writeList(KEY_SPEAKERS, ConfiguredSpeaker.serializer(), current)
        return current
    }

    fun updateSpeaker(oldIp: String, newIp: String, customName: String?): List<ConfiguredSpeaker> {
        val normOld = UrlUtils.normalizeIpAddress(oldIp)
        val normNew = UrlUtils.normalizeIpAddress(newIp)
        val current = getConfiguredSpeakers().toMutableList()
        val existingIdx = current.indexOfFirst { it.ipAddress == normOld }
        val updated = ConfiguredSpeaker(
            ipAddress = normNew,
            customName = customName?.trim()?.ifBlank { null },
            cachedUid = if (normOld == normNew && existingIdx >= 0) current[existingIdx].cachedUid else null,
            cachedRoomName = if (normOld == normNew && existingIdx >= 0) current[existingIdx].cachedRoomName else null,
            cachedModel = if (normOld == normNew && existingIdx >= 0) current[existingIdx].cachedModel else null,
        )
        if (existingIdx >= 0) {
            current[existingIdx] = updated
        } else {
            current.add(updated)
        }
        // Deduplicate if user edited IP onto an existing entry
        val deduped = current.distinctBy { it.ipAddress }
        writeList(KEY_SPEAKERS, ConfiguredSpeaker.serializer(), deduped)
        return deduped
    }

    fun updateSpeakerMetadata(ip: String, uid: String, roomName: String, model: String) {
        val normIp = UrlUtils.normalizeIpAddress(ip)
        val current = getConfiguredSpeakers().toMutableList()
        val idx = current.indexOfFirst { it.ipAddress == normIp }
        if (idx >= 0) {
            val prev = current[idx]
            if (prev.cachedUid != uid || prev.cachedRoomName != roomName || prev.cachedModel != model) {
                current[idx] = prev.copy(
                    cachedUid = uid.ifBlank { prev.cachedUid },
                    cachedRoomName = roomName.ifBlank { prev.cachedRoomName },
                    cachedModel = model.ifBlank { prev.cachedModel },
                )
                writeList(KEY_SPEAKERS, ConfiguredSpeaker.serializer(), current)
            }
        }
    }

    fun removeSpeaker(ipOrUid: String): List<ConfiguredSpeaker> {
        val target = ipOrUid.trim()
        val normIp = UrlUtils.normalizeIpAddress(target)
        val filtered = getConfiguredSpeakers().filterNot {
            it.ipAddress == normIp || (!it.cachedUid.isNullOrBlank() && it.cachedUid == target)
        }
        writeList(KEY_SPEAKERS, ConfiguredSpeaker.serializer(), filtered)
        return filtered
    }

    // Custom Favorites
    fun getCustomFavorites(): List<FavoriteItem> =
        readList(KEY_FAVORITES, FavoriteItem.serializer())

    fun addCustomFavorite(item: FavoriteItem): FavoriteItem {
        val created = item.copy(
            id = item.id.ifBlank { UUID.randomUUID().toString() },
            source = "custom",
            playable = true,
        )
        val updated = listOf(created) + getCustomFavorites().filterNot { it.id == created.id }
        writeList(KEY_FAVORITES, FavoriteItem.serializer(), updated)
        return created
    }

    fun updateCustomFavorite(
        favoriteId: String,
        title: String? = null,
        subtitle: String? = null,
        isQuickTile: Boolean? = null,
    ): FavoriteItem? {
        val list = getCustomFavorites().toMutableList()
        val idx = list.indexOfFirst { it.id == favoriteId }
        if (idx < 0) return null
        val prev = list[idx]
        val next = prev.copy(
            title = title ?: prev.title,
            subtitle = subtitle ?: prev.subtitle,
            isQuickTile = isQuickTile ?: prev.isQuickTile,
        )
        list[idx] = next
        writeList(KEY_FAVORITES, FavoriteItem.serializer(), list)
        return next
    }

    fun deleteCustomFavorite(favoriteId: String) {
        val filtered = getCustomFavorites().filterNot { it.id == favoriteId }
        writeList(KEY_FAVORITES, FavoriteItem.serializer(), filtered)
    }

    // Radio Stations
    fun getRadioStations(): List<RadioStation> =
        readList(KEY_RADIO, RadioStation.serializer())

    fun addRadioStation(station: RadioStation): RadioStation {
        val created = station.copy(id = station.id.ifBlank { UUID.randomUUID().toString() })
        val list = getRadioStations().toMutableList()
        val existingIdx = list.indexOfFirst { it.streamUrl.equals(created.streamUrl, ignoreCase = true) }
        if (existingIdx >= 0) {
            list[existingIdx] = created.copy(id = list[existingIdx].id)
        } else {
            list.add(created)
        }
        writeList(KEY_RADIO, RadioStation.serializer(), list)
        return created
    }

    fun updateRadioStation(
        stationId: String,
        name: String? = null,
        streamUrl: String? = null,
        genre: String? = null,
        lastOk: Boolean? = null,
        lastError: String? = null,
        contentType: String? = null,
    ): RadioStation? {
        val list = getRadioStations().toMutableList()
        val idx = list.indexOfFirst { it.id == stationId }
        if (idx < 0) return null
        val prev = list[idx]
        val next = prev.copy(
            name = name ?: prev.name,
            streamUrl = streamUrl ?: prev.streamUrl,
            genre = genre ?: prev.genre,
            lastOk = lastOk ?: prev.lastOk,
            lastError = lastError ?: prev.lastError,
            contentType = contentType ?: prev.contentType,
        )
        list[idx] = next
        writeList(KEY_RADIO, RadioStation.serializer(), list)
        return next
    }

    fun deleteRadioStation(stationId: String) {
        val filtered = getRadioStations().filterNot { it.id == stationId }
        writeList(KEY_RADIO, RadioStation.serializer(), filtered)
    }

    // Recent Plays (max 50)
    fun getRecentPlays(limit: Int = 20): List<RecentPlayItem> =
        readList(KEY_RECENT, RecentPlayItem.serializer()).take(limit)

    fun recordRecentPlay(item: RecentPlayItem) {
        val stamped = item.copy(
            id = item.id.ifBlank { UUID.randomUUID().toString() },
            playedAt = item.playedAt.ifBlank { Instant.now().toString() },
        )
        val current = readList(KEY_RECENT, RecentPlayItem.serializer())
            .filterNot {
                it.title == stamped.title && it.kind == stamped.kind &&
                    ((!stamped.itemId.isNullOrBlank() && it.itemId == stamped.itemId) ||
                        (!stamped.uri.isNullOrBlank() && it.uri == stamped.uri))
            }
        val updated = (listOf(stamped) + current).take(MAX_RECENT_ITEMS)
        writeList(KEY_RECENT, RecentPlayItem.serializer(), updated)
    }

    // Local saved playlists fallback when Sonos SaveQueue fails
    fun saveLocalPlaylist(title: String, items: List<QueueItem>): SavedPlaylist {
        val playlist = SavedPlaylist(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            items = items,
            createdAt = Instant.now().toString(),
        )
        val current = readList(KEY_PLAYLISTS, SavedPlaylist.serializer())
        writeList(KEY_PLAYLISTS, SavedPlaylist.serializer(), listOf(playlist) + current)
        return playlist
    }

    private fun <T> readList(key: String, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(serializer), raw)
        }.getOrDefault(emptyList())
    }

    private fun <T> writeList(
        key: String,
        serializer: kotlinx.serialization.KSerializer<T>,
        value: List<T>,
    ) {
        val encoded = json.encodeToString(ListSerializer(serializer), value)
        prefs.edit().putString(key, encoded).apply()
    }

    companion object {
        private const val PREFS_NAME = "sonos_direct_local_store"
        private const val KEY_SPEAKERS = "configured_speakers"
        private const val KEY_FAVORITES = "custom_favorites"
        private const val KEY_RADIO = "radio_stations"
        private const val KEY_RECENT = "recent_plays"
        private const val KEY_PLAYLISTS = "saved_playlists"
        private const val MAX_RECENT_ITEMS = 50
    }
}
