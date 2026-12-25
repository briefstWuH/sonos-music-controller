package de.sonosmusiccontroller.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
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
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.ui.components.AlarmsSheet
import de.sonosmusiccontroller.app.ui.components.AmazonAuthPromptDialog
import de.sonosmusiccontroller.app.ui.components.MiniPlayerBar
import de.sonosmusiccontroller.app.ui.components.NfcWriteDialog
import de.sonosmusiccontroller.app.ui.components.NowPlayingSheet
import de.sonosmusiccontroller.app.ui.components.RadioBrowserSheet
import de.sonosmusiccontroller.app.ui.components.SceneEditorDialog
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
    onRequestExportBackup: () -> Unit = {},
    onRequestImportBackup: () -> Unit = {},
    onRequestAutoPauseOnCall: (Boolean) -> Unit = {},
) {
    val configuration = LocalConfiguration.current
    val useNavigationRail = configuration.screenWidthDp >= 600
    var currentTab by rememberSaveable { mutableStateOf(AppDestination.HOME) }
    var showSceneEditor by remember { mutableStateOf(false) }
    var editingScene by remember { mutableStateOf<SonosScene?>(null) }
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
                onDiscover = viewModel::discoverDevices,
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
                onOpenDevices = { currentTab = AppDestination.DEVICES },
                onPauseAll = viewModel::pauseAllSpeakers,
                onStartPartyMode = viewModel::startPartyMode,
                onUngroupAll = viewModel::ungroupAll,
                onOpenAlarms = { viewModel.setAlarmsSheetOpen(true) },
                onRunScene = viewModel::runScene,
                onAddScene = {
                    editingScene = null
                    showSceneEditor = true
                },
                onEditScene = { scene ->
                    editingScene = scene
                    showSceneEditor = true
                },
                onPlayAudioInput = { input -> viewModel.playAudioInput(input) },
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
                onDismissAmazonBanner = { viewModel.setAmazonBannerDismissed(true) },
                onShowAmazonBanner = { viewModel.setAmazonBannerDismissed(false) },
                onOpenUrl = onOpenUrl,
                onOpenBrowseItem = viewModel::openBrowseItem,
                onPopBrowse = viewModel::popBrowseLevel,
                onPlayItem = viewModel::playMusicItem,
                onPlayTrackInContext = { track, context ->
                    viewModel.playMusicItem(track, "play_now", false, context)
                },
                onAddFavorite = { viewModel.addMusicItemToFavorites(it) },
                onLoadMore = viewModel::loadMoreSearchResults,
                onSelectHistoryItem = viewModel::selectSearchHistoryItem,
                onRemoveHistoryItem = viewModel::removeSearchHistoryItem,
                onClearHistory = viewModel::clearSearchHistory,
                onLoadMoreBrowse = viewModel::loadMoreBrowseLevel,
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
                onPlayTrackInContext = { track, context ->
                    viewModel.playMusicItem(track, "play_now", false, context)
                },
                onAddMusicItemFavorite = { viewModel.addMusicItemToFavorites(it) },
                onBeginAmazonAuth = viewModel::beginAmazonAuth,
                onCompleteAmazonAuth = viewModel::completeAmazonAuth,
                onLogoutAmazonAuth = viewModel::logoutAmazonAuth,
                onOpenUrl = onOpenUrl,
                onUpdateLibraryFilter = viewModel::updateLibraryFilter,
                onRefreshPlaylists = viewModel::refreshPlaylists,
                onOpenSonosPlaylist = viewModel::openSonosPlaylist,
                onLoadMoreSonosPlaylistTracks = viewModel::loadMoreSonosPlaylistTracks,
                onOpenLocalPlaylist = viewModel::openLocalPlaylist,
                onClosePlaylistDetail = viewModel::closePlaylistDetail,
                onPlaySonosPlaylist = { pl, action, shuffle ->
                    viewModel.playSonosPlaylist(pl, action, shuffle)
                },
                onPlayLocalPlaylist = { pl, action, shuffle ->
                    viewModel.playLocalPlaylist(pl, action, shuffle)
                },
                onDeleteSonosPlaylist = viewModel::deleteSonosPlaylist,
                onDeleteLocalPlaylist = viewModel::deleteLocalPlaylist,
                onOpenRadioBrowser = { viewModel.setRadioBrowserSheetOpen(true) },
                onOpenLocalLibraryRoot = viewModel::openLocalLibraryRoot,
                onOpenLocalLibraryItem = viewModel::openLocalLibraryItem,
                onLoadMoreLocalLibrary = viewModel::loadMoreLocalLibrary,
                onPopLocalLibrary = viewModel::popLocalLibraryLevel,
                onPlayLocalLibraryItem = { item, action ->
                    viewModel.playLocalLibraryItem(item, action)
                },
                onLoadMoreBrowse = viewModel::loadMoreBrowseLevel,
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
                onLoadMore = viewModel::loadMoreQueue,
                onFilterChange = viewModel::updateQueueFilter,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeat,
                modifier = modifier,
            )
            AppDestination.DEVICES -> DevicesSettingsScreen(
                state = state,
                onSelectDevice = viewModel::selectDevice,
                onSetVolume = { vol, id -> viewModel.setVolume(vol, id) },
                onToggleMute = { id -> viewModel.toggleMute(id) },
                onDiscover = viewModel::discoverDevices,
                onAddSpeaker = viewModel::addSpeaker,
                onUpdateSpeaker = viewModel::updateSpeaker,
                onRemoveSpeaker = viewModel::removeSpeaker,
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
                onSetThemeMode = viewModel::setThemeMode,
                onSetDynamicColor = viewModel::setDynamicColor,
                onBeginAmazonAuth = viewModel::beginAmazonAuth,
                onCompleteAmazonAuth = viewModel::completeAmazonAuth,
                onLogoutAmazonAuth = viewModel::logoutAmazonAuth,
                onOpenUrl = onOpenUrl,
                onPauseAll = viewModel::pauseAllSpeakers,
                onStartPartyMode = viewModel::startPartyMode,
                onUngroupAll = viewModel::ungroupAll,
                onOpenAlarms = { viewModel.setAlarmsSheetOpen(true) },
                onSetLedState = { enabled -> viewModel.setLedState(enabled) },
                onSetButtonLockState = { locked -> viewModel.setButtonLockState(locked) },
                onSetVolumeLimit = { id, max -> viewModel.setVolumeLimit(id, max) },
                onPlayAudioInput = { input -> viewModel.playAudioInput(input) },
                onRequestAutoPauseOnCall = onRequestAutoPauseOnCall,
                onSetResumeAfterCall = viewModel::setResumeAfterCall,
                onOpenNfcWrite = { viewModel.setNfcWriteDialogOpen(true) },
                onRequestExportBackup = onRequestExportBackup,
                onRequestImportBackup = onRequestImportBackup,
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
                                    viewModel.clearLocalLibraryStack()
                                    viewModel.closePlaylistDetail()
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
                                    viewModel.clearLocalLibraryStack()
                                    viewModel.closePlaylistDetail()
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

    if (state.nowPlayingOpen && state.activeStatus != null) {
        NowPlayingSheet(
            status = state.activeStatus,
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
            devices = state.devices,
            onSelectDevice = viewModel::selectDevice,
            isFavorited = state.isCurrentTrackFavorited,
            onSaveFavorite = viewModel::saveCurrentTrackToFavorites,
            onOpenQueue = {
                viewModel.setNowPlayingOpen(false)
                currentTab = AppDestination.QUEUE
            },
            onSetSleepTimerEndOfTrack = viewModel::setSleepTimerEndOfTrack,
            onRampVolumeDown = { viewModel.rampVolumeDown(0) },
        )
    }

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

    if (state.alarmsSheetOpen) {
        AlarmsSheet(
            alarms = state.alarms,
            loading = state.alarmsLoading,
            devices = state.devices,
            favorites = state.allFavorites,
            radioStations = state.radioStations,
            sonosPlaylists = state.sonosPlaylists,
            onRefresh = viewModel::refreshAlarms,
            onCreateAlarm = viewModel::createAlarm,
            onUpdateAlarm = viewModel::updateAlarm,
            onToggleEnabled = viewModel::toggleAlarmEnabled,
            onDeleteAlarm = viewModel::deleteAlarm,
            onDismiss = { viewModel.setAlarmsSheetOpen(false) },
        )
    }

    if (state.radioBrowserSheetOpen) {
        RadioBrowserSheet(
            query = state.radioBrowserQuery,
            countryCode = state.radioBrowserCountry,
            tag = state.radioBrowserTag,
            results = state.radioBrowserResults,
            loading = state.radioBrowserLoading,
            error = state.radioBrowserError,
            onQueryChange = viewModel::updateRadioBrowserQuery,
            onCountryChange = viewModel::updateRadioBrowserCountry,
            onTagChange = viewModel::updateRadioBrowserTag,
            onSearch = viewModel::searchRadioBrowser,
            onLoadTop = viewModel::loadTopRadioBrowser,
            onPreview = viewModel::previewRadioBrowserStation,
            onSave = viewModel::saveRadioBrowserStation,
            onDismiss = { viewModel.setRadioBrowserSheetOpen(false) },
        )
    }

    if (state.nfcWriteDialogOpen || state.nfcWritePendingAction != null) {
        NfcWriteDialog(
            pendingAction = state.nfcWritePendingAction,
            favorites = state.allFavorites,
            radioStations = state.radioStations,
            scenes = state.scenes,
            onStartWrite = viewModel::startNfcWrite,
            onCancelWrite = viewModel::cancelNfcWrite,
            onDismiss = { viewModel.setNfcWriteDialogOpen(false) },
        )
    }

    if (showSceneEditor) {
        SceneEditorDialog(
            initialScene = editingScene,
            devices = state.devices,
            favorites = state.allFavorites,
            radioStations = state.radioStations,
            sonosPlaylists = state.sonosPlaylists,
            localPlaylists = state.localPlaylists,
            onDismiss = {
                showSceneEditor = false
                editingScene = null
            },
            onSave = { scene ->
                showSceneEditor = false
                editingScene = null
                viewModel.saveScene(scene)
            },
            onDelete = { id ->
                showSceneEditor = false
                editingScene = null
                viewModel.deleteScene(id)
            },
        )
    }

    if (state.pendingBackupImportJson != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissBackupImport,
            title = { Text("Backup wiederherstellen?") },
            text = {
                Text(
                    "Möchtest du die gesicherten Einstellungen mit deinen vorhandenen Daten " +
                        "zusammenführen oder sie vollständig ersetzen? " +
                        "Amazon-Music-Anmeldedaten bleiben unberührt.",
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmBackupImport(merge = true) }) {
                    Text("Zusammenführen", maxLines = 1)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = viewModel::dismissBackupImport) {
                        Text("Abbrechen", maxLines = 1)
                    }
                    TextButton(onClick = { viewModel.confirmBackupImport(merge = false) }) {
                        Text("Ersetzen", maxLines = 1)
                    }
                }
            },
        )
    }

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
