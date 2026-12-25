package de.sonosmusiccontroller.app.ui.state

import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.AudioInputInfo
import de.sonosmusiccontroller.app.data.model.DeviceHardwareSettings
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalLibraryItem
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.NfcTagAction
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.RadioBrowserStation
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosAlarm
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.data.security.AppPreferences
import java.util.Locale

data class BrowseLevel(
    val itemId: String,
    val title: String,
    val service: String = "amazon",
    val itemType: String = "container",
    val canPlay: Boolean = false,
    val items: List<MusicItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null,
)

data class LocalBrowseLevel(
    val objectId: String,
    val title: String,
    val items: List<LocalLibraryItem> = emptyList(),
    val total: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
)

data class MainUiState(
    val preferences: AppPreferences = AppPreferences(),
    val isInitializing: Boolean = true,
    val isRefreshing: Boolean = false,
    val pollingActive: Boolean = false,
    val devices: List<DeviceInfo> = emptyList(),
    val groups: List<SpeakerGroup> = emptyList(),
    val selectedDeviceId: String = "",
    val activeStatus: DeviceStatus? = null,
    val soundSettings: SoundSettings? = null,
    val isDiscovering: Boolean = false,
    val isSavingSpeaker: Boolean = false,

    // Queue
    val queueItems: List<QueueItem> = emptyList(),
    val queueTotal: Int = 0,
    val queueLoading: Boolean = false,
    val queueLoadingMore: Boolean = false,
    val queueFilterQuery: String = "",

    // Amazon & Search
    val amazonAuth: AmazonAuthStatus = AmazonAuthStatus(),
    val amazonAuthPromptVisible: Boolean = false,
    val amazonAuthBusy: Boolean = false,
    val searchQuery: String = "",
    val selectedCategory: String = "all",
    val searchCategories: List<String> = DEFAULT_SEARCH_CATEGORIES,
    val searchResults: List<MusicItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchLoadingMore: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchPerformed: Boolean = false,
    val searchError: String? = null,
    val searchHistory: List<String> = emptyList(),

    // Browse drill-down stack
    val browseStack: List<BrowseLevel> = emptyList(),
    val amazonLibraryItems: List<MusicItem> = emptyList(),
    val amazonLibraryLoading: Boolean = false,
    val amazonLibraryError: String? = null,
    val libraryFilterQuery: String = "",

    // Playlists (Phase 1)
    val sonosPlaylists: List<SonosPlaylist> = emptyList(),
    val localPlaylists: List<SavedPlaylist> = emptyList(),
    val playlistsLoading: Boolean = false,
    val selectedSonosPlaylist: SonosPlaylist? = null,
    val selectedSonosPlaylistTracks: List<QueueItem> = emptyList(),
    val selectedSonosPlaylistTotal: Int = 0,
    val selectedSonosPlaylistLoading: Boolean = false,
    val selectedSonosPlaylistLoadingMore: Boolean = false,
    val selectedLocalPlaylist: SavedPlaylist? = null,
    val householdActionBusy: Boolean = false,

    // Favorites & Recent
    val sonosFavorites: List<FavoriteItem> = emptyList(),
    val customFavorites: List<FavoriteItem> = emptyList(),
    val recentPlays: List<RecentPlayItem> = emptyList(),
    val favoritesLoading: Boolean = false,

    // Radio & Radio Browser (Phase 3)
    val radioStations: List<RadioStation> = emptyList(),
    val radioLoading: Boolean = false,
    val radioValidationResult: ValidateRadioResponse? = null,
    val radioValidating: Boolean = false,
    val radioBrowserResults: List<RadioBrowserStation> = emptyList(),
    val radioBrowserLoading: Boolean = false,
    val radioBrowserError: String? = null,
    val radioBrowserQuery: String = "",
    val radioBrowserCountry: String = "DE",
    val radioBrowserTag: String = "",
    val radioBrowserSheetOpen: Boolean = false,

    // Local Music Library & Audio Inputs (Phase 3)
    val hasLocalLibrary: Boolean = false,
    val localLibraryStack: List<LocalBrowseLevel> = emptyList(),
    val audioInputs: List<AudioInputInfo> = emptyList(),

    // Alarms, Hardware, Limits & Scenes (Phase 2)
    val alarms: List<SonosAlarm> = emptyList(),
    val alarmsLoading: Boolean = false,
    val alarmsSheetOpen: Boolean = false,
    val hardwareSettings: DeviceHardwareSettings? = null,
    val volumeLimits: Map<String, Int> = emptyMap(),
    val scenes: List<SonosScene> = emptyList(),

    // NFC, Backup & Call Auto-Pause (Phase 4)
    val nfcWriteDialogOpen: Boolean = false,
    val nfcWritePendingAction: NfcTagAction? = null,
    val pendingBackupImportJson: String? = null,
    val backupBusy: Boolean = false,
    val callPermissionGranted: Boolean = false,

    // Modals & notifications
    val nowPlayingOpen: Boolean = false,
    val soundSheetOpen: Boolean = false,
    val pendingOpenUrl: String? = null,
    val snackbarMessage: String? = null,
    val volumeHudText: String? = null,
) {
    val activeDevice: DeviceInfo?
        get() = devices.firstOrNull { it.id == selectedDeviceId }
            ?: devices.firstOrNull { it.online }
            ?: devices.firstOrNull()

    val quickTiles: List<FavoriteItem>
        get() = (customFavorites + sonosFavorites)
            .filter { it.isQuickTile && it.playable }
            .ifEmpty { (customFavorites + sonosFavorites).filter { it.playable }.take(6) }

    val allFavorites: List<FavoriteItem>
        get() = customFavorites + sonosFavorites

    val isCurrentTrackFavorited: Boolean
        get() {
            val track = activeStatus?.currentTrack ?: return false
            val normalizedUri = track.uri?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            val normalizedTitle = track.title.trim().lowercase(Locale.ROOT)
            val normalizedSource = track.source.trim().lowercase(Locale.ROOT)
            if (normalizedUri == null && normalizedTitle.isEmpty()) return false
            return customFavorites.any { fav ->
                val favUri = fav.uri?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                if (normalizedUri != null && favUri != null) {
                    favUri == normalizedUri
                } else if (normalizedTitle.isNotEmpty()) {
                    val favTitle = fav.title.trim().lowercase(Locale.ROOT)
                    if (favTitle != normalizedTitle) {
                        false
                    } else if (normalizedSource.isEmpty()) {
                        true
                    } else {
                        val favService = fav.service?.trim()?.lowercase(Locale.ROOT).orEmpty()
                        favService.isEmpty() || favService == normalizedSource
                    }
                } else {
                    false
                }
            }
        }

    companion object {
        val DEFAULT_SEARCH_CATEGORIES = listOf(
            "all",
            "tracks",
            "albums",
            "playlists",
            "artists",
            "podcasts",
            "episodes",
        )
    }
}
