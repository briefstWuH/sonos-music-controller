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
import de.sonosmusiccontroller.app.data.model.SonosScene
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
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

    fun replaceConfiguredSpeakers(list: List<ConfiguredSpeaker>) {
        writeList(KEY_SPEAKERS, ConfiguredSpeaker.serializer(), list)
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

    fun replaceCustomFavorites(list: List<FavoriteItem>) {
        writeList(KEY_FAVORITES, FavoriteItem.serializer(), list)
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

    fun replaceRadioStations(list: List<RadioStation>) {
        writeList(KEY_RADIO, RadioStation.serializer(), list)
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

    fun getSavedPlaylists(): List<SavedPlaylist> =
        readList(KEY_PLAYLISTS, SavedPlaylist.serializer())

    fun deleteSavedPlaylist(playlistId: String) {
        val filtered = getSavedPlaylists().filterNot { it.id == playlistId }
        writeList(KEY_PLAYLISTS, SavedPlaylist.serializer(), filtered)
    }

    fun replaceSavedPlaylists(list: List<SavedPlaylist>) {
        writeList(KEY_PLAYLISTS, SavedPlaylist.serializer(), list)
    }

    // Search History (max 15, case-insensitive deduplication, newest first)
    fun getSearchHistory(limit: Int = MAX_SEARCH_HISTORY): List<String> =
        readList(KEY_SEARCH_HISTORY, String.serializer()).take(limit.coerceAtLeast(0))

    fun recordSearchQuery(query: String): List<String> {
        val current = readList(KEY_SEARCH_HISTORY, String.serializer())
        val updated = updateSearchHistoryList(current, query, MAX_SEARCH_HISTORY)
        if (updated != current) {
            writeList(KEY_SEARCH_HISTORY, String.serializer(), updated)
        }
        return updated
    }

    fun removeSearchQuery(query: String): List<String> {
        val current = readList(KEY_SEARCH_HISTORY, String.serializer())
        val updated = removeSearchHistoryItem(current, query)
        writeList(KEY_SEARCH_HISTORY, String.serializer(), updated)
        return updated
    }

    fun clearSearchHistory() {
        writeList(KEY_SEARCH_HISTORY, String.serializer(), emptyList())
    }

    fun replaceSearchHistory(list: List<String>) {
        val seen = mutableSetOf<String>()
        val cleaned = list.map { it.trim() }
            .filter { it.isNotBlank() && seen.add(it.lowercase()) }
            .take(MAX_SEARCH_HISTORY)
        writeList(KEY_SEARCH_HISTORY, String.serializer(), cleaned)
    }

    // Scenes
    fun getScenes(): List<SonosScene> =
        readList(KEY_SCENES, SonosScene.serializer())

    fun upsertScene(scene: SonosScene): List<SonosScene> {
        val clean = scene.copy(
            id = scene.id.trim().ifBlank { UUID.randomUUID().toString() },
            name = scene.name.trim(),
        )
        val current = getScenes().toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) {
            current[idx] = clean
        } else {
            current.add(clean)
        }
        writeList(KEY_SCENES, SonosScene.serializer(), current)
        return current
    }

    fun deleteScene(sceneId: String): List<SonosScene> {
        val filtered = getScenes().filterNot { it.id == sceneId }
        writeList(KEY_SCENES, SonosScene.serializer(), filtered)
        return filtered
    }

    fun replaceScenes(list: List<SonosScene>) {
        writeList(KEY_SCENES, SonosScene.serializer(), list)
    }

    // Volume Limits (10..100 per device)
    fun getVolumeLimits(): Map<String, Int> {
        val raw = prefs.getString(KEY_VOLUME_LIMITS, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), Int.serializer()), raw)
                .mapValues { (_, v) -> v.coerceIn(MIN_VOLUME_LIMIT, MAX_VOLUME_LIMIT) }
        }.getOrDefault(emptyMap())
    }

    fun getVolumeLimit(deviceId: String): Int? = getVolumeLimits()[deviceId]

    fun setVolumeLimit(deviceId: String, maxVolume: Int?): Map<String, Int> {
        val key = deviceId.trim()
        val current = getVolumeLimits().toMutableMap()
        if (key.isNotBlank()) {
            if (maxVolume == null) {
                current.remove(key)
            } else {
                current[key] = maxVolume.coerceIn(MIN_VOLUME_LIMIT, MAX_VOLUME_LIMIT)
            }
            writeVolumeLimits(current)
        }
        return current
    }

    fun replaceVolumeLimits(limits: Map<String, Int>) {
        val cleaned = limits.entries
            .filter { it.key.isNotBlank() }
            .associate { (k, v) -> k.trim() to v.coerceIn(MIN_VOLUME_LIMIT, MAX_VOLUME_LIMIT) }
        writeVolumeLimits(cleaned)
    }

    private fun writeVolumeLimits(limits: Map<String, Int>) {
        val encoded = json.encodeToString(MapSerializer(String.serializer(), Int.serializer()), limits)
        prefs.edit().putString(KEY_VOLUME_LIMITS, encoded).apply()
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
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_SCENES = "sonos_scenes"
        private const val KEY_VOLUME_LIMITS = "volume_limits"
        private const val MAX_RECENT_ITEMS = 50
        private const val MIN_VOLUME_LIMIT = 10
        private const val MAX_VOLUME_LIMIT = 100
        const val MAX_SEARCH_HISTORY = 15

        fun updateSearchHistoryList(
            current: List<String>,
            newQuery: String,
            maxItems: Int = MAX_SEARCH_HISTORY,
        ): List<String> {
            val trimmed = newQuery.trim()
            val limit = maxItems.coerceAtLeast(0)
            if (trimmed.isBlank()) return current.take(limit)
            val filtered = current.filterNot { it.equals(trimmed, ignoreCase = true) }
            return (listOf(trimmed) + filtered).take(limit)
        }

        fun removeSearchHistoryItem(current: List<String>, query: String): List<String> {
            val trimmed = query.trim()
            if (trimmed.isBlank()) return current
            return current.filterNot { it.equals(trimmed, ignoreCase = true) }
        }
    }
}
