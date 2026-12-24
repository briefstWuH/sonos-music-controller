package de.sonosmusiccontroller.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.ui.components.AmazonAuthPromptDialog
import de.sonosmusiccontroller.app.ui.components.MiniPlayerBar
import de.sonosmusiccontroller.app.ui.components.NowPlayingSheet
import de.sonosmusiccontroller.app.ui.components.SoundSettingsSheet
import de.sonosmusiccontroller.app.ui.screens.DevicesSettingsScreen
import de.sonosmusiccontroller.app.ui.screens.HomeScreen
import de.sonosmusiccontroller.app.ui.screens.LibraryScreen
import de.sonosmusiccontroller.app.ui.screens.QueueScreen
import de.sonosmusiccontroller.app.ui.screens.SearchScreen
import de.sonosmusiccontroller.app.ui.state.MainUiState
import de.sonosmusiccontroller.app.ui.state.SonosViewModel

enum class AppDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    HOME("home", "Start", Icons.Rounded.Home),
    SEARCH("search", "Suche", Icons.Rounded.Search),
    LIBRARY("library", "Bibliothek", Icons.Rounded.LibraryMusic),
    QUEUE("queue", "Liste", Icons.AutoMirrored.Rounded.QueueMusic),
    DEVICES("devices", "Räume", Icons.Rounded.Speaker),
}

@Composable
fun SonosAppShell(
    state: MainUiState,
    viewModel: SonosViewModel,
    initialTabRoute: String?,
    onTabConsumed: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val configuration = LocalConfiguration.current
    val useNavigationRail = configuration.screenWidthDp >= 600
    var currentTab by rememberSaveable { mutableStateOf(AppDestination.HOME) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(initialTabRoute) {
        if (!initialTabRoute.isNullOrBlank()) {
            AppDestination.entries.firstOrNull { it.route.equals(initialTabRoute, ignoreCase = true) }
                ?.let { currentTab = it }
            onTabConsumed()
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.consumeSnackbar()
    }

    LaunchedEffect(state.pendingOpenUrl) {
        val url = state.pendingOpenUrl ?: return@LaunchedEffect
        onOpenUrl(url)
        viewModel.consumePendingOpenUrl()
    }

    val contentBody: @Composable (Modifier) -> Unit = { modifier ->
        when (currentTab) {
            AppDestination.HOME -> HomeScreen(
                state = state,
                onRefresh = { viewModel.refreshAll() },
                onSelectDevice = viewModel::selectDevice,
                onOpenNowPlaying = { viewModel.setNowPlayingOpen(true) },
                onOpenSoundSettings = { viewModel.setSoundSheetOpen(true) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onPrevious = viewModel::skipPrevious,
                onNext = viewModel::skipNext,
                onVolumeChange = { viewModel.setVolume(it) },
                onToggleMute = { viewModel.toggleMute() },
                onPlayFavorite = viewModel::playFavorite,
                onPlayRecent = viewModel::playRecentItem,
                onOpenLibrary = { currentTab = AppDestination.LIBRARY },
                onOpenSettings = { currentTab = AppDestination.DEVICES },
                modifier = modifier,
            )
            AppDestination.SEARCH -> SearchScreen(
                state = state,
                onQueryChange = viewModel::updateSearchQuery,
                onSelectCategory = viewModel::selectSearchCategory,
                onSearch = viewModel::performSearch,
                onBeginAmazonAuth = viewModel::beginAmazonAuth,
                onCompleteAmazonAuth = viewModel::completeAmazonAuth,
                onLogoutAmazonAuth = viewModel::logoutAmazonAuth,
                onOpenUrl = onOpenUrl,
                onOpenBrowseItem = viewModel::openBrowseItem,
                onPopBrowse = viewModel::popBrowseLevel,
                onPlayItem = viewModel::playMusicItem,
                onAddFavorite = { viewModel.addMusicItemToFavorites(it) },
                modifier = modifier,
            )
            AppDestination.LIBRARY -> LibraryScreen(
                state = state,
                onRefreshFavorites = viewModel::refreshFavorites,
                onPlayFavorite = viewModel::playFavorite,
                onCreateFavorite = viewModel::createCustomFavorite,
                onUpdateFavorite = viewModel::updateFavorite,
                onToggleQuickTile = viewModel::toggleFavoriteQuickTile,
                onDeleteFavorite = viewModel::deleteFavorite,
                onRefreshRadio = viewModel::refreshRadio,
                onPlayRadio = viewModel::playRadioStation,
                onCreateRadio = viewModel::createRadioStation,
                onDeleteRadio = viewModel::deleteRadioStation,
                onValidateRadio = viewModel::validateRadioUrl,
                onClearRadioValidation = viewModel::clearRadioValidation,
                onImportSonosRadio = viewModel::importSonosRadio,
                onLoadAmazonRoot = viewModel::loadAmazonLibraryRoot,
                onOpenBrowseItem = viewModel::openBrowseItem,
                onPopBrowse = viewModel::popBrowseLevel,
                onPlayMusicItem = viewModel::playMusicItem,
                onAddMusicItemFavorite = { viewModel.addMusicItemToFavorites(it) },
                onBeginAmazonAuth = viewModel::beginAmazonAuth,
                onCompleteAmazonAuth = viewModel::completeAmazonAuth,
                onLogoutAmazonAuth = viewModel::logoutAmazonAuth,
                onOpenUrl = onOpenUrl,
                onRefreshLocal = viewModel::refreshLocalMedia,
                onScanLocal = viewModel::scanLocalMedia,
                onPlayLocal = viewModel::playLocalTrack,
                modifier = modifier,
            )
            AppDestination.QUEUE -> QueueScreen(
                state = state,
                onRefresh = { viewModel.refreshQueue() },
                onPlayItem = viewModel::playQueueItem,
                onRemoveItem = viewModel::removeQueueItem,
                onReorder = viewModel::reorderQueue,
                onClearQueue = viewModel::clearQueue,
                onSaveQueue = viewModel::saveQueue,
                modifier = modifier,
            )
            AppDestination.DEVICES -> DevicesSettingsScreen(
                state = state,
                onSelectDevice = viewModel::selectDevice,
                onSetVolume = { vol, id -> viewModel.setVolume(vol, id) },
                onToggleMute = { id -> viewModel.toggleMute(id) },
                onDiscover = viewModel::discoverDevices,
                onAddManualDevice = viewModel::addManualDevice,
                onRemoveManualDevice = viewModel::removeManualDevice,
                onCreateGroup = viewModel::createGroup,
                onRemoveGroupMember = viewModel::removeGroupMember,
                onSetGroupVolume = viewModel::setGroupVolume,
                onSetGroupMute = viewModel::setGroupMute,
                onUpdateSound = { bass, treble, loudness, balance ->
                    viewModel.updateSound(
                        bass = bass,
                        treble = treble,
                        loudness = loudness,
                        balance = balance,
                    )
                },
                onSaveConnection = viewModel::saveConnectionSettings,
                onTestConnection = { viewModel.testConnection(silent = false) },
                onSetThemeMode = viewModel::setThemeMode,
                onSetDynamicColor = viewModel::setDynamicColor,
                onBeginAmazonAuth = viewModel::beginAmazonAuth,
                onCompleteAmazonAuth = viewModel::completeAmazonAuth,
                onLogoutAmazonAuth = viewModel::logoutAmazonAuth,
                onOpenUrl = onOpenUrl,
                modifier = modifier,
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!useNavigationRail) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MiniPlayerBar(
                        status = state.activeStatus,
                        backendUrl = state.preferences.backendUrl,
                        onOpenNowPlaying = { viewModel.setNowPlayingOpen(true) },
                        onTogglePlayPause = viewModel::togglePlayPause,
                        onNext = viewModel::skipNext,
                    )
                    NavigationBar {
                        AppDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = currentTab == dest,
                                onClick = {
                                    viewModel.clearBrowseStack()
                                    currentTab = dest
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label, maxLines = 1) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (useNavigationRail) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail {
                        AppDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = currentTab == dest,
                                onClick = {
                                    viewModel.clearBrowseStack()
                                    currentTab = dest
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label, maxLines = 1) },
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        contentBody(Modifier.fillMaxSize())
                        MiniPlayerBar(
                            status = state.activeStatus,
                            backendUrl = state.preferences.backendUrl,
                            onOpenNowPlaying = { viewModel.setNowPlayingOpen(true) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNext = viewModel::skipNext,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            } else {
                contentBody(Modifier.fillMaxSize())
            }

            // Volume HUD pill when pressing hardware volume keys
            AnimatedVisibility(
                visible = state.volumeHudText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    shadowElevation = 6.dp,
                ) {
                    Text(
                        text = state.volumeHudText.orEmpty(),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

    // Fullscreen Now-Playing modal sheet
    if (state.nowPlayingOpen && state.activeStatus != null) {
        NowPlayingSheet(
            status = state.activeStatus,
            backendUrl = state.preferences.backendUrl,
            onDismiss = { viewModel.setNowPlayingOpen(false) },
            onTogglePlayPause = viewModel::togglePlayPause,
            onStop = viewModel::stopPlayback,
            onPrevious = viewModel::skipPrevious,
            onNext = viewModel::skipNext,
            onSeek = viewModel::seekTo,
            onToggleShuffle = viewModel::toggleShuffle,
            onCycleRepeat = viewModel::cycleRepeat,
            onToggleCrossfade = viewModel::toggleCrossfade,
            onSetSleepTimer = viewModel::setSleepTimer,
            onVolumeChange = { viewModel.setVolume(it) },
            onToggleMute = { viewModel.toggleMute() },
            onOpenSoundSettings = { viewModel.setSoundSheetOpen(true) },
        )
    }

    // Sound EQ modal sheet
    if (state.soundSheetOpen) {
        SoundSettingsSheet(
            roomName = state.activeDevice?.name ?: state.activeStatus?.roomName.orEmpty(),
            sound = state.soundSettings,
            onDismiss = { viewModel.setSoundSheetOpen(false) },
            onUpdateSound = { bass, treble, loudness, balance ->
                viewModel.updateSound(
                    bass = bass,
                    treble = treble,
                    loudness = loudness,
                    balance = balance,
                )
            },
        )
    }

    // Amazon Auth prompt dialog on AMAZON_AUTH_REQUIRED
    if (state.amazonAuthPromptVisible) {
        AmazonAuthPromptDialog(
            status = state.amazonAuth,
            busy = state.amazonAuthBusy,
            onBeginAuth = viewModel::beginAmazonAuth,
            onCompleteAuth = viewModel::completeAmazonAuth,
            onDismiss = viewModel::dismissAmazonPrompt,
        )
    }
}
