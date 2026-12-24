package de.sonosmusiccontroller.app.ui.state

import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.HealthResponse
import de.sonosmusiccontroller.app.data.model.LocalTrack
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.MusicServiceInfo
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.data.security.AppPreferences

data class BrowseLevel(
    val itemId: String,
    val title: String,
    val service: String = "amazon",
    val items: List<MusicItem> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null,
)

data class MainUiState(
    val preferences: AppPreferences = AppPreferences(),
    val isInitializing: Boolean = true,
    val isRefreshing: Boolean = false,
    val socketConnected: Boolean = false,
    val health: HealthResponse? = null,
    val healthCheckInProgress: Boolean = false,
    val healthCheckError: String? = null,
    val devices: List<DeviceInfo> = emptyList(),
    val groups: List<SpeakerGroup> = emptyList(),
    val selectedDeviceId: String = "",
    val activeStatus: DeviceStatus? = null,
    val soundSettings: SoundSettings? = null,
    val isDiscovering: Boolean = false,

    // Queue
    val queueItems: List<QueueItem> = emptyList(),
    val queueTotal: Int = 0,
    val queueLoading: Boolean = false,

    // Amazon & Search
    val amazonAuth: AmazonAuthStatus = AmazonAuthStatus(),
    val amazonAuthPromptVisible: Boolean = false,
    val amazonAuthBusy: Boolean = false,
    val musicServices: List<MusicServiceInfo> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: String = "all",
    val searchCategories: List<String> = DEFAULT_SEARCH_CATEGORIES,
    val searchResults: List<MusicItem> = emptyList(),
    val searchLoading: Boolean = false,
    val searchHasMore: Boolean = false,
    val searchPerformed: Boolean = false,
    val searchError: String? = null,

    // Browse drill-down stack (used both in Search drill-down and Amazon Library)
    val browseStack: List<BrowseLevel> = emptyList(),
    val amazonLibraryItems: List<MusicItem> = emptyList(),
    val amazonLibraryLoading: Boolean = false,
    val amazonLibraryError: String? = null,

    // Favorites & Recent
    val sonosFavorites: List<FavoriteItem> = emptyList(),
    val customFavorites: List<FavoriteItem> = emptyList(),
    val recentPlays: List<RecentPlayItem> = emptyList(),
    val favoritesLoading: Boolean = false,

    // Radio
    val radioStations: List<RadioStation> = emptyList(),
    val radioLoading: Boolean = false,
    val radioValidationResult: ValidateRadioResponse? = null,
    val radioValidating: Boolean = false,

    // Local Media
    val localMediaEnabled: Boolean = false,
    val localMediaDir: String = "",
    val localTracks: List<LocalTrack> = emptyList(),
    val localTotal: Int = 0,
    val localQuery: String = "",
    val localLoading: Boolean = false,
    val localScanning: Boolean = false,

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
