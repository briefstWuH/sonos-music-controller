package de.sonosmusiccontroller.app.data.direct

import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.AppBackupPayload
import de.sonosmusiccontroller.app.data.model.BackupImportSummary
import de.sonosmusiccontroller.app.data.model.ConfiguredSpeaker
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.data.security.ThemeMode
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.Locale

/**
 * Exportiert und importiert App-Konfigurationen als JSON.
 * Amazon-Tokens und geheime Zugangsdaten werden niemals exportiert.
 */
class AppBackupManager(
    private val json: Json = backupJson,
) {
    fun exportPayload(
        localStore: DirectLocalStore,
        credentialStore: SecureCredentialStore,
    ): AppBackupPayload {
        val prefs = credentialStore.current()
        return AppBackupPayload(
            backupVersion = CURRENT_BACKUP_VERSION,
            exportedAt = Instant.now().toString(),
            configuredSpeakers = localStore.getConfiguredSpeakers(),
            customFavorites = localStore.getCustomFavorites(),
            radioStations = localStore.getRadioStations(),
            savedPlaylists = localStore.getSavedPlaylists(),
            scenes = localStore.getScenes(),
            searchHistory = localStore.getSearchHistory(),
            volumeLimits = localStore.getVolumeLimits(),
            themeMode = prefs.themeMode.name,
            dynamicColor = prefs.dynamicColor,
        )
    }

    fun exportJson(
        localStore: DirectLocalStore,
        credentialStore: SecureCredentialStore,
    ): String {
        return exportJsonFromPayload(exportPayload(localStore, credentialStore))
    }

    fun exportJsonFromPayload(payload: AppBackupPayload): String {
        return json.encodeToString(AppBackupPayload.serializer(), payload)
    }

    fun parseBackupJson(rawJson: String): Result<AppBackupPayload> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Die Backup-Datei ist leer."))
        }

        val decoded = try {
            json.decodeFromString(AppBackupPayload.serializer(), trimmed)
        } catch (e: Exception) {
            return Result.failure(
                IllegalArgumentException("Die Backup-Datei enthält kein gültiges JSON-Format.", e),
            )
        }

        if (decoded.backupVersion !in 1..CURRENT_BACKUP_VERSION) {
            return Result.failure(
                IllegalArgumentException(
                    "Backup-Version ${decoded.backupVersion} wird von dieser App-Version nicht unterstützt.",
                ),
            )
        }

        return Result.success(sanitizePayload(decoded))
    }

    fun importPayload(
        payload: AppBackupPayload,
        localStore: DirectLocalStore,
        credentialStore: SecureCredentialStore,
        merge: Boolean,
    ): BackupImportSummary {
        val cleanIncoming = sanitizePayload(payload)
        val target = if (merge) {
            val existing = exportPayload(localStore, credentialStore)
            mergeBackupPayloads(existing, cleanIncoming)
        } else {
            cleanIncoming
        }

        localStore.replaceConfiguredSpeakers(target.configuredSpeakers)
        localStore.replaceCustomFavorites(target.customFavorites)
        localStore.replaceRadioStations(target.radioStations)
        localStore.replaceSavedPlaylists(target.savedPlaylists)
        localStore.replaceScenes(target.scenes)
        localStore.replaceSearchHistory(target.searchHistory)
        localStore.replaceVolumeLimits(target.volumeLimits)

        val resolvedTheme = runCatching {
            ThemeMode.valueOf(cleanIncoming.themeMode.trim().uppercase(Locale.ROOT))
        }.getOrDefault(ThemeMode.SYSTEM)
        credentialStore.updateThemeMode(resolvedTheme)
        credentialStore.updateDynamicColor(cleanIncoming.dynamicColor)

        return BackupImportSummary(
            speakers = cleanIncoming.configuredSpeakers.size,
            favorites = cleanIncoming.customFavorites.size,
            radioStations = cleanIncoming.radioStations.size,
            playlists = cleanIncoming.savedPlaylists.size,
            scenes = cleanIncoming.scenes.size,
        )
    }

    fun importJson(
        rawJson: String,
        localStore: DirectLocalStore,
        credentialStore: SecureCredentialStore,
        merge: Boolean,
    ): Result<BackupImportSummary> {
        return parseBackupJson(rawJson).map { payload ->
            importPayload(payload, localStore, credentialStore, merge)
        }
    }

    companion object {
        const val CURRENT_BACKUP_VERSION = 1
        private const val MIN_VOLUME_LIMIT = 10
        private const val MAX_VOLUME_LIMIT = 100

        private val backupJson: Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = true
            prettyPrint = true
            isLenient = true
        }

        fun mergeBackupPayloads(
            existing: AppBackupPayload,
            incoming: AppBackupPayload,
        ): AppBackupPayload {
            val cleanExisting = sanitizePayload(existing)
            val cleanIncoming = sanitizePayload(incoming)

            val mergedSpeakers = mergeSpeakers(cleanExisting.configuredSpeakers, cleanIncoming.configuredSpeakers)
            val mergedFavorites = mergeFavorites(cleanExisting.customFavorites, cleanIncoming.customFavorites)
            val mergedRadio = mergeRadioStations(cleanExisting.radioStations, cleanIncoming.radioStations)
            val mergedPlaylists = mergePlaylists(cleanExisting.savedPlaylists, cleanIncoming.savedPlaylists)
            val mergedScenes = mergeScenes(cleanExisting.scenes, cleanIncoming.scenes)
            val mergedSearchHistory = mergeSearchHistory(cleanExisting.searchHistory, cleanIncoming.searchHistory)
            val mergedVolumeLimits = buildMap {
                putAll(cleanExisting.volumeLimits)
                putAll(cleanIncoming.volumeLimits)
            }

            return AppBackupPayload(
                backupVersion = CURRENT_BACKUP_VERSION,
                exportedAt = cleanIncoming.exportedAt.ifBlank { cleanExisting.exportedAt },
                configuredSpeakers = mergedSpeakers,
                customFavorites = mergedFavorites,
                radioStations = mergedRadio,
                savedPlaylists = mergedPlaylists,
                scenes = mergedScenes,
                searchHistory = mergedSearchHistory,
                volumeLimits = mergedVolumeLimits,
                themeMode = cleanIncoming.themeMode,
                dynamicColor = cleanIncoming.dynamicColor,
            )
        }

        private fun sanitizePayload(payload: AppBackupPayload): AppBackupPayload {
            val speakers = payload.configuredSpeakers
                .mapNotNull { speaker ->
                    val normalizedIp = UrlUtils.normalizeIpAddress(speaker.ipAddress)
                    if (!UrlUtils.isValidIpv4(normalizedIp)) {
                        null
                    } else {
                        speaker.copy(
                            ipAddress = normalizedIp,
                            customName = speaker.customName?.trim()?.ifBlank { null },
                        )
                    }
                }
                .distinctBy { it.ipAddress }

            val radioStations = payload.radioStations
                .mapNotNull { station ->
                    val cleanName = station.name.trim()
                    val cleanUrl = station.streamUrl.trim()
                    if (cleanName.isBlank() || !UrlUtils.isValidStreamUrl(cleanUrl)) {
                        null
                    } else {
                        station.copy(
                            name = cleanName,
                            streamUrl = cleanUrl,
                        )
                    }
                }
                .distinctBy { it.streamUrl.lowercase(Locale.ROOT) }

            val favorites = payload.customFavorites
                .filter { it.title.isNotBlank() }

            val playlists = payload.savedPlaylists
                .filter { it.title.isNotBlank() }
                .map { it.copy(title = it.title.trim()) }

            val scenes = payload.scenes
                .filter { it.name.isNotBlank() }
                .map { it.copy(id = it.id.trim(), name = it.name.trim()) }

            val seenHistory = mutableSetOf<String>()
            val searchHistory = payload.searchHistory
                .map { it.trim() }
                .filter { it.isNotBlank() && seenHistory.add(it.lowercase(Locale.ROOT)) }
                .take(DirectLocalStore.MAX_SEARCH_HISTORY)

            val volumeLimits = payload.volumeLimits.entries
                .filter { it.key.isNotBlank() }
                .associate { (k, v) -> k.trim() to v.coerceIn(MIN_VOLUME_LIMIT, MAX_VOLUME_LIMIT) }

            val themeMode = runCatching {
                ThemeMode.valueOf(payload.themeMode.trim().uppercase(Locale.ROOT))
            }.getOrDefault(ThemeMode.SYSTEM).name

            return payload.copy(
                backupVersion = payload.backupVersion.coerceIn(1, CURRENT_BACKUP_VERSION),
                configuredSpeakers = speakers,
                customFavorites = favorites,
                radioStations = radioStations,
                savedPlaylists = playlists,
                scenes = scenes,
                searchHistory = searchHistory,
                volumeLimits = volumeLimits,
                themeMode = themeMode,
            )
        }

        private fun mergeSpeakers(
            existing: List<ConfiguredSpeaker>,
            incoming: List<ConfiguredSpeaker>,
        ): List<ConfiguredSpeaker> {
            val result = existing.toMutableList()
            val seenIps = existing.map { it.ipAddress }.toMutableSet()
            for (speaker in incoming) {
                if (seenIps.add(speaker.ipAddress)) {
                    result.add(speaker)
                }
            }
            return result
        }

        private fun mergeFavorites(
            existing: List<FavoriteItem>,
            incoming: List<FavoriteItem>,
        ): List<FavoriteItem> {
            val seenIds = mutableSetOf<String>()
            val seenContentKeys = mutableSetOf<String>()
            val result = mutableListOf<FavoriteItem>()

            for (item in existing + incoming) {
                val idKey = item.id.trim().takeIf { it.isNotEmpty() }
                val contentKey = favoriteContentKey(item)
                if (idKey != null && idKey in seenIds) continue
                if (contentKey != null && contentKey in seenContentKeys) continue
                if (idKey != null) seenIds.add(idKey)
                if (contentKey != null) seenContentKeys.add(contentKey)
                result.add(item)
            }
            return result
        }

        private fun favoriteContentKey(item: FavoriteItem): String? {
            val uri = item.uri?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            if (uri != null) return "uri:$uri"
            val itemId = item.itemId?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            if (itemId != null) return "item:$itemId"
            return null
        }

        private fun mergeRadioStations(
            existing: List<RadioStation>,
            incoming: List<RadioStation>,
        ): List<RadioStation> {
            val seenUrls = mutableSetOf<String>()
            val result = mutableListOf<RadioStation>()
            for (station in existing + incoming) {
                val key = station.streamUrl.trim().lowercase(Locale.ROOT)
                if (seenUrls.add(key)) {
                    result.add(station)
                }
            }
            return result
        }

        private fun mergePlaylists(
            existing: List<SavedPlaylist>,
            incoming: List<SavedPlaylist>,
        ): List<SavedPlaylist> {
            val seenIds = mutableSetOf<String>()
            val seenTitles = mutableSetOf<String>()
            val result = mutableListOf<SavedPlaylist>()
            for (playlist in existing + incoming) {
                val idKey = playlist.id.trim().takeIf { it.isNotEmpty() }
                val titleKey = playlist.title.trim().lowercase(Locale.ROOT)
                if (idKey != null && idKey in seenIds) continue
                if (titleKey.isNotEmpty() && titleKey in seenTitles) continue
                if (idKey != null) seenIds.add(idKey)
                if (titleKey.isNotEmpty()) seenTitles.add(titleKey)
                result.add(playlist)
            }
            return result
        }

        private fun mergeScenes(
            existing: List<SonosScene>,
            incoming: List<SonosScene>,
        ): List<SonosScene> {
            val seenIds = mutableSetOf<String>()
            val result = mutableListOf<SonosScene>()
            for (scene in existing + incoming) {
                val idKey = scene.id.trim()
                if (idKey.isNotEmpty() && !seenIds.add(idKey)) continue
                result.add(scene)
            }
            return result
        }

        private fun mergeSearchHistory(
            existing: List<String>,
            incoming: List<String>,
        ): List<String> {
            val seen = mutableSetOf<String>()
            return (existing + incoming)
                .map { it.trim() }
                .filter { it.isNotBlank() && seen.add(it.lowercase(Locale.ROOT)) }
                .take(DirectLocalStore.MAX_SEARCH_HISTORY)
        }
    }
}
