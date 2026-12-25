package de.sonosmusiccontroller.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalLibraryItem
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.ui.components.AmazonStatusCard
import de.sonosmusiccontroller.app.ui.components.ArtworkImage
import de.sonosmusiccontroller.app.ui.components.EmptyStateCard
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.LocalBrowseLevel
import de.sonosmusiccontroller.app.ui.state.MainUiState

@Composable
fun LibraryScreen(
    state: MainUiState,
    onRefreshFavorites: () -> Unit,
    onPlayFavorite: (FavoriteItem) -> Unit,
    onCreateFavorite: (title: String, subtitle: String?, uri: String?, isQuickTile: Boolean) -> Unit,
    onUpdateFavorite: (id: String, title: String, subtitle: String?, isQuickTile: Boolean) -> Unit,
    onToggleQuickTile: (FavoriteItem) -> Unit,
    onDeleteFavorite: (String) -> Unit,
    onRefreshRadio: () -> Unit,
    onPlayRadio: (RadioStation) -> Unit,
    onCreateRadio: (name: String, url: String, genre: String?, validate: Boolean) -> Unit,
    onDeleteRadio: (String) -> Unit,
    onValidateRadio: (String) -> Unit,
    onClearRadioValidation: () -> Unit,
    onImportSonosRadio: () -> Unit,
    onLoadAmazonRoot: () -> Unit,
    onOpenBrowseItem: (MusicItem) -> Unit,
    onPopBrowse: () -> Unit,
    onPlayMusicItem: (MusicItem, String, Boolean) -> Unit,
    onAddMusicItemFavorite: (MusicItem) -> Unit,
    onBeginAmazonAuth: () -> Unit,
    onCompleteAmazonAuth: () -> Unit,
    onLogoutAmazonAuth: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    onPlayTrackInContext: ((MusicItem, MusicItem) -> Unit)? = null,
    onUpdateLibraryFilter: ((String) -> Unit)? = null,
    onRefreshPlaylists: (() -> Unit)? = null,
    onOpenSonosPlaylist: ((SonosPlaylist) -> Unit)? = null,
    onLoadMoreSonosPlaylistTracks: (() -> Unit)? = null,
    onOpenLocalPlaylist: ((SavedPlaylist) -> Unit)? = null,
    onClosePlaylistDetail: (() -> Unit)? = null,
    onPlaySonosPlaylist: ((SonosPlaylist, String, Boolean) -> Unit)? = null,
    onPlayLocalPlaylist: ((SavedPlaylist, String, Boolean) -> Unit)? = null,
    onDeleteSonosPlaylist: ((String) -> Unit)? = null,
    onDeleteLocalPlaylist: ((String) -> Unit)? = null,
    onOpenRadioBrowser: (() -> Unit)? = null,
    onOpenLocalLibraryRoot: (() -> Unit)? = null,
    onOpenLocalLibraryItem: ((LocalLibraryItem) -> Unit)? = null,
    onLoadMoreLocalLibrary: (() -> Unit)? = null,
    onPopLocalLibrary: (() -> Unit)? = null,
    onPlayLocalLibraryItem: ((LocalLibraryItem, String) -> Unit)? = null,
    onLoadMoreBrowse: (() -> Unit)? = null,
) {
    val tabs = remember(state.hasLocalLibrary) {
        buildList {
            add("Sonos-Favoriten")
            add("Meine Favoriten")
            add("Playlists")
            add("Radio")
            add("Amazon-Bibliothek")
            if (state.hasLocalLibrary) {
                add("Musikbibliothek")
            }
        }
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    val safeTab = selectedTab.coerceIn(0, tabs.lastIndex)

    LaunchedEffect(tabs.size) {
        if (selectedTab > tabs.lastIndex) {
            selectedTab = tabs.lastIndex
        }
    }

    var filterVisible by remember { mutableStateOf(state.libraryFilterQuery.isNotBlank()) }
    var showCreateFavDialog by remember { mutableStateOf(false) }
    var editingFavorite by remember { mutableStateOf<FavoriteItem?>(null) }
    var showCreateRadioDialog by remember { mutableStateOf(false) }
    var deletingSonosPlaylist by remember { mutableStateOf<SonosPlaylist?>(null) }
    var deletingLocalPlaylist by remember { mutableStateOf<SavedPlaylist?>(null) }

    LaunchedEffect(safeTab) {
        when (safeTab) {
            2 -> onRefreshPlaylists?.invoke()
            4 -> if (state.amazonLibraryItems.isEmpty() && state.amazonAuth.authenticated) {
                onLoadAmazonRoot()
            }
            5 -> if (state.localLibraryStack.isEmpty()) {
                onOpenLocalLibraryRoot?.invoke()
            }
        }
    }

    val activeBrowseLevel = state.browseStack.lastOrNull()
    if (safeTab == 4 && activeBrowseLevel != null) {
        BrowseDetailScreen(
            level = activeBrowseLevel,
            onBack = onPopBrowse,
            onOpenContainer = onOpenBrowseItem,
            onPlayItem = onPlayMusicItem,
            onAddFavorite = onAddMusicItemFavorite,
            onPlayTrackInContext = onPlayTrackInContext,
            onLoadMore = onLoadMoreBrowse,
            modifier = modifier,
        )
        return
    }

    if (safeTab == 2 && (state.selectedSonosPlaylist != null || state.selectedLocalPlaylist != null)) {
        PlaylistDetailView(
            sonosPlaylist = state.selectedSonosPlaylist,
            sonosTracks = state.selectedSonosPlaylistTracks,
            sonosTotal = state.selectedSonosPlaylistTotal,
            sonosLoading = state.selectedSonosPlaylistLoading,
            sonosLoadingMore = state.selectedSonosPlaylistLoadingMore,
            localPlaylist = state.selectedLocalPlaylist,
            onBack = { onClosePlaylistDetail?.invoke() },
            onPlayNow = { shuffle ->
                state.selectedSonosPlaylist?.let { onPlaySonosPlaylist?.invoke(it, "play_now", shuffle) }
                state.selectedLocalPlaylist?.let { onPlayLocalPlaylist?.invoke(it, "play_now", shuffle) }
            },
            onAddToQueue = {
                state.selectedSonosPlaylist?.let { onPlaySonosPlaylist?.invoke(it, "add_to_queue", false) }
                state.selectedLocalPlaylist?.let { onPlayLocalPlaylist?.invoke(it, "add_to_queue", false) }
            },
            onLoadMore = onLoadMoreSonosPlaylistTracks,
            modifier = modifier,
        )
        return
    }

    val filterQuery = state.libraryFilterQuery.trim()
    val filterSupportedTab = safeTab in 0..3

    val filteredSonosFavorites = remember(state.sonosFavorites, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.sonosFavorites
        } else {
            state.sonosFavorites.filter { fav ->
                fav.title.contains(filterQuery, ignoreCase = true) ||
                    fav.subtitle.orEmpty().contains(filterQuery, ignoreCase = true)
            }
        }
    }
    val filteredCustomFavorites = remember(state.customFavorites, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.customFavorites
        } else {
            state.customFavorites.filter { fav ->
                fav.title.contains(filterQuery, ignoreCase = true) ||
                    fav.subtitle.orEmpty().contains(filterQuery, ignoreCase = true)
            }
        }
    }
    val filteredSonosPlaylists = remember(state.sonosPlaylists, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.sonosPlaylists
        } else {
            state.sonosPlaylists.filter { it.title.contains(filterQuery, ignoreCase = true) }
        }
    }
    val filteredLocalPlaylists = remember(state.localPlaylists, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.localPlaylists
        } else {
            state.localPlaylists.filter { it.title.contains(filterQuery, ignoreCase = true) }
        }
    }
    val filteredRadioStations = remember(state.radioStations, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.radioStations
        } else {
            state.radioStations.filter { station ->
                station.name.contains(filterQuery, ignoreCase = true) ||
                    station.genre.orEmpty().contains(filterQuery, ignoreCase = true) ||
                    station.streamUrl.contains(filterQuery, ignoreCase = true)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Bibliothek",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (filterSupportedTab && onUpdateLibraryFilter != null) {
                        IconButton(
                            onClick = {
                                if (filterVisible) {
                                    filterVisible = false
                                    onUpdateLibraryFilter("")
                                } else {
                                    filterVisible = true
                                }
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = if (filterVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (filterVisible) "Filter schließen" else "Bibliothek filtern",
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            when (safeTab) {
                                0, 1 -> onRefreshFavorites()
                                2 -> onRefreshPlaylists?.invoke()
                                3 -> onRefreshRadio()
                                4 -> onLoadAmazonRoot()
                                5 -> onOpenLocalLibraryRoot?.invoke()
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Aktualisieren")
                    }
                }
            }

            if (filterVisible && filterSupportedTab && onUpdateLibraryFilter != null) {
                OutlinedTextField(
                    value = state.libraryFilterQuery,
                    onValueChange = onUpdateLibraryFilter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("Favoriten, Playlists oder Radio filtern …") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.libraryFilterQuery.isNotEmpty()) {
                            IconButton(onClick = { onUpdateLibraryFilter("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Filter leeren")
                            }
                        }
                    },
                )
            }

            ScrollableTabRow(
                selectedTabIndex = safeTab,
                edgePadding = 12.dp,
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = safeTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) },
                    )
                }
            }

            when (safeTab) {
                0 -> FavoritesListTab(
                    favorites = filteredSonosFavorites,
                    loading = state.favoritesLoading,
                    isCustom = false,
                    emptyTitle = if (filterQuery.isNotEmpty()) "Keine passenden Favoriten" else "Keine Sonos-Favoriten",
                    emptyMessage = if (filterQuery.isNotEmpty()) {
                        "Für „$filterQuery“ wurden keine Sonos-Favoriten gefunden."
                    } else {
                        "In der Sonos-App gespeicherte Favoriten erscheinen hier automatisch."
                    },
                    onPlay = onPlayFavorite,
                    onEdit = {},
                    onTogglePin = {},
                    onDelete = {},
                )
                1 -> FavoritesListTab(
                    favorites = filteredCustomFavorites,
                    loading = state.favoritesLoading,
                    isCustom = true,
                    emptyTitle = if (filterQuery.isNotEmpty()) "Keine passenden Favoriten" else "Noch keine eigenen Favoriten",
                    emptyMessage = if (filterQuery.isNotEmpty()) {
                        "Für „$filterQuery“ wurden keine eigenen Favoriten gefunden."
                    } else {
                        "Speichere Titel, Playlists oder Streams und pinne sie als Schnellstart-Kachel."
                    },
                    onPlay = onPlayFavorite,
                    onEdit = { editingFavorite = it },
                    onTogglePin = onToggleQuickTile,
                    onDelete = { onDeleteFavorite(it.id) },
                )
                2 -> PlaylistsTab(
                    sonosPlaylists = filteredSonosPlaylists,
                    localPlaylists = filteredLocalPlaylists,
                    loading = state.playlistsLoading,
                    filterQuery = filterQuery,
                    onOpenSonos = { onOpenSonosPlaylist?.invoke(it) },
                    onPlaySonos = { playlist, action, shuffle ->
                        onPlaySonosPlaylist?.invoke(playlist, action, shuffle)
                    },
                    onDeleteSonos = { deletingSonosPlaylist = it },
                    onOpenLocal = { onOpenLocalPlaylist?.invoke(it) },
                    onPlayLocal = { playlist, action, shuffle ->
                        onPlayLocalPlaylist?.invoke(playlist, action, shuffle)
                    },
                    onDeleteLocal = { deletingLocalPlaylist = it },
                )
                3 -> RadioTab(
                    stations = filteredRadioStations,
                    loading = state.radioLoading,
                    filterQuery = filterQuery,
                    onPlay = onPlayRadio,
                    onDelete = { onDeleteRadio(it.id) },
                    onImportSonos = onImportSonosRadio,
                    onOpenBrowser = onOpenRadioBrowser,
                    onAddClick = {
                        onClearRadioValidation()
                        showCreateRadioDialog = true
                    },
                )
                4 -> AmazonLibraryTab(
                    state = state,
                    onLoadRoot = onLoadAmazonRoot,
                    onOpenItem = onOpenBrowseItem,
                    onPlayItem = onPlayMusicItem,
                    onAddFavorite = onAddMusicItemFavorite,
                    onBeginAuth = onBeginAmazonAuth,
                    onCompleteAuth = onCompleteAmazonAuth,
                    onLogout = onLogoutAmazonAuth,
                    onOpenUrl = onOpenUrl,
                )
                5 -> LocalMusicLibraryTab(
                    stack = state.localLibraryStack,
                    onLoadRoot = { onOpenLocalLibraryRoot?.invoke() },
                    onOpenItem = { onOpenLocalLibraryItem?.invoke(it) },
                    onPop = { onPopLocalLibrary?.invoke() },
                    onPlayItem = { item, action -> onPlayLocalLibraryItem?.invoke(item, action) },
                    onLoadMore = onLoadMoreLocalLibrary,
                )
            }
        }

        if (safeTab == 1) {
            FloatingActionButton(
                onClick = { showCreateFavDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 92.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Favorit hinzufügen")
            }
        } else if (safeTab == 3) {
            FloatingActionButton(
                onClick = {
                    onClearRadioValidation()
                    showCreateRadioDialog = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 92.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Radiosender hinzufügen")
            }
        }
    }

    if (showCreateFavDialog) {
        FavoriteDialog(
            titleHeading = "Neuer Favorit",
            initialTitle = "",
            initialSubtitle = "",
            initialUri = "",
            initialQuickTile = true,
            showUriField = true,
            onDismiss = { showCreateFavDialog = false },
            onConfirm = { title, subtitle, uri, pin ->
                showCreateFavDialog = false
                onCreateFavorite(title, subtitle, uri, pin)
            },
        )
    }

    editingFavorite?.let { fav ->
        FavoriteDialog(
            titleHeading = "Favorit bearbeiten",
            initialTitle = fav.title,
            initialSubtitle = fav.subtitle.orEmpty(),
            initialUri = fav.uri.orEmpty(),
            initialQuickTile = fav.isQuickTile,
            showUriField = false,
            onDismiss = { editingFavorite = null },
            onConfirm = { title, subtitle, _, pin ->
                editingFavorite = null
                onUpdateFavorite(fav.id, title, subtitle, pin)
            },
        )
    }

    if (showCreateRadioDialog) {
        AddRadioDialog(
            validating = state.radioValidating,
            validationResult = state.radioValidationResult,
            onValidate = onValidateRadio,
            onDismiss = { showCreateRadioDialog = false },
            onConfirm = { name, url, genre ->
                showCreateRadioDialog = false
                onCreateRadio(name, url, genre, true)
            },
        )
    }

    deletingSonosPlaylist?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deletingSonosPlaylist = null },
            title = { Text("Sonos-Playlist löschen?") },
            text = { Text("Die Playlist „${playlist.title}“ wird dauerhaft aus deinem Sonos-System entfernt.") },
            confirmButton = {
                Button(
                    onClick = {
                        deletingSonosPlaylist = null
                        onDeleteSonosPlaylist?.invoke(playlist.id)
                    },
                ) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSonosPlaylist = null }) {
                    Text("Abbrechen")
                }
            },
        )
    }

    deletingLocalPlaylist?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deletingLocalPlaylist = null },
            title = { Text("Lokale Playlist löschen?") },
            text = { Text("Die lokal gespeicherte Playlist „${playlist.title}“ wird dauerhaft gelöscht.") },
            confirmButton = {
                Button(
                    onClick = {
                        deletingLocalPlaylist = null
                        onDeleteLocalPlaylist?.invoke(playlist.id)
                    },
                ) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingLocalPlaylist = null }) {
                    Text("Abbrechen")
                }
            },
        )
    }
}

@Composable
private fun FavoritesListTab(
    favorites: List<FavoriteItem>,
    loading: Boolean,
    isCustom: Boolean,
    emptyTitle: String,
    emptyMessage: String,
    onPlay: (FavoriteItem) -> Unit,
    onEdit: (FavoriteItem) -> Unit,
    onTogglePin: (FavoriteItem) -> Unit,
    onDelete: (FavoriteItem) -> Unit,
) {
    when {
        loading && favorites.isEmpty() -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        favorites.isEmpty() -> {
            Box(Modifier.padding(16.dp)) {
                EmptyStateCard(
                    icon = if (isCustom) Icons.Rounded.Favorite else Icons.Rounded.Star,
                    title = emptyTitle,
                    message = emptyMessage,
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(favorites, key = { "${it.source}_${it.id}" }) { fav ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = fav.playable) { onPlay(fav) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkImage(
                                rawUrl = fav.albumArtUrl,
                                contentDescription = fav.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier.size(52.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fav.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        fav.subtitle?.takeIf { it.isNotBlank() },
                                        if (fav.isQuickTile) "Schnellstart" else null,
                                    ).joinToString(" • ").ifBlank { if (isCustom) "Eigener Favorit" else "Sonos-Favorit" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isCustom) {
                                IconButton(onClick = { onTogglePin(fav) }, modifier = Modifier.size(44.dp)) {
                                    Icon(
                                        imageVector = if (fav.isQuickTile) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "Schnellstart umschalten",
                                        tint = if (fav.isQuickTile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onEdit(fav) }, modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Bearbeiten")
                                }
                                IconButton(onClick = { onDelete(fav) }, modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Löschen")
                                }
                            } else if (fav.playable) {
                                IconButton(onClick = { onPlay(fav) }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Abspielen")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTab(
    sonosPlaylists: List<SonosPlaylist>,
    localPlaylists: List<SavedPlaylist>,
    loading: Boolean,
    filterQuery: String,
    onOpenSonos: (SonosPlaylist) -> Unit,
    onPlaySonos: (SonosPlaylist, String, Boolean) -> Unit,
    onDeleteSonos: (SonosPlaylist) -> Unit,
    onOpenLocal: (SavedPlaylist) -> Unit,
    onPlayLocal: (SavedPlaylist, String, Boolean) -> Unit,
    onDeleteLocal: (SavedPlaylist) -> Unit,
) {
    when {
        loading && sonosPlaylists.isEmpty() && localPlaylists.isEmpty() -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        sonosPlaylists.isEmpty() && localPlaylists.isEmpty() -> {
            Box(Modifier.padding(16.dp)) {
                EmptyStateCard(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    title = if (filterQuery.isNotEmpty()) "Keine passenden Playlists" else "Keine Playlists vorhanden",
                    message = if (filterQuery.isNotEmpty()) {
                        "Für „$filterQuery“ wurden keine Playlists gefunden."
                    } else {
                        "Speichere die aktuelle Warteschlange als Playlist oder lege Playlists in der Sonos-App an."
                    },
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (sonosPlaylists.isNotEmpty()) {
                    item(key = "header_sonos_playlists") {
                        Text(
                            text = "Sonos-Playlists",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                        )
                    }
                    items(sonosPlaylists, key = { "sonos_${it.id}" }) { playlist ->
                        PlaylistRow(
                            title = playlist.title,
                            subtitle = playlist.trackCount?.let { "$it Titel" } ?: "Sonos-Playlist",
                            albumArtUrl = playlist.albumArtUrl,
                            onOpen = { onOpenSonos(playlist) },
                            onPlayNow = { onPlaySonos(playlist, "play_now", false) },
                            onShuffle = { onPlaySonos(playlist, "play_now", true) },
                            onAddToQueue = { onPlaySonos(playlist, "add_to_queue", false) },
                            onDelete = { onDeleteSonos(playlist) },
                        )
                    }
                }

                if (localPlaylists.isNotEmpty()) {
                    item(key = "header_local_playlists") {
                        Text(
                            text = "Lokal gespeichert",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(
                                top = if (sonosPlaylists.isNotEmpty()) 12.dp else 4.dp,
                                bottom = 2.dp,
                            ),
                        )
                    }
                    items(localPlaylists, key = { "local_${it.id}" }) { playlist ->
                        PlaylistRow(
                            title = playlist.title,
                            subtitle = "${playlist.items.size} Titel",
                            albumArtUrl = playlist.items.firstOrNull()?.albumArtUrl,
                            onOpen = { onOpenLocal(playlist) },
                            onPlayNow = { onPlayLocal(playlist, "play_now", false) },
                            onShuffle = { onPlayLocal(playlist, "play_now", true) },
                            onAddToQueue = { onPlayLocal(playlist, "add_to_queue", false) },
                            onDelete = { onDeleteLocal(playlist) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    title: String,
    subtitle: String,
    albumArtUrl: String?,
    onOpen: () -> Unit,
    onPlayNow: () -> Unit,
    onShuffle: () -> Unit,
    onAddToQueue: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                rawUrl = albumArtUrl,
                contentDescription = title,
                cornerRadius = 10.dp,
                fallbackIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                modifier = Modifier.size(52.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onPlayNow, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Abspielen")
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Weitere Optionen")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Öffnen") },
                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Jetzt abspielen") },
                        leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onPlayNow()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Zufallswiedergabe") },
                        leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onShuffle()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("In Warteschlange") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddToQueue()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Löschen") },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailView(
    sonosPlaylist: SonosPlaylist?,
    sonosTracks: List<QueueItem>,
    sonosTotal: Int,
    sonosLoading: Boolean,
    sonosLoadingMore: Boolean,
    localPlaylist: SavedPlaylist?,
    onBack: () -> Unit,
    onPlayNow: (shuffle: Boolean) -> Unit,
    onAddToQueue: () -> Unit,
    onLoadMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val title = sonosPlaylist?.title ?: localPlaylist?.title.orEmpty()
    val tracks = if (sonosPlaylist != null) sonosTracks else localPlaylist?.items.orEmpty()
    val totalCount = if (sonosPlaylist != null) {
        maxOf(sonosTotal, tracks.size)
    } else {
        tracks.size
    }
    val subtitle = if (sonosPlaylist != null && totalCount > tracks.size) {
        "${tracks.size} von $totalCount Titeln"
    } else {
        "$totalCount Titel"
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück")
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onAddToQueue, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = "In Warteschlange",
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { onPlayNow(false) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Abspielen")
            }
            OutlinedButton(
                onClick = { onPlayNow(true) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Zufall")
            }
        }

        Spacer(Modifier.height(6.dp))

        when {
            sonosPlaylist != null && sonosLoading && tracks.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            tracks.isEmpty() -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = "Keine Titel",
                        message = "Diese Playlist enthält aktuell keine Titel.",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = tracks,
                        key = { idx, track -> "${track.uri}_${track.title}_$idx" },
                    ) { idx, track ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ArtworkImage(
                                    rawUrl = track.albumArtUrl,
                                    contentDescription = track.title,
                                    cornerRadius = 8.dp,
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title.ifBlank { "Titel ${idx + 1}" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = listOfNotNull(
                                        track.artist.takeIf { it.isNotBlank() },
                                        track.album.takeIf { it.isNotBlank() },
                                        Formatters.formatDuration(track.durationSeconds)
                                            .takeIf { track.durationSeconds > 0 },
                                    ).joinToString(" • ").ifBlank { "Titel ${idx + 1}" }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    if (sonosPlaylist != null && tracks.size < sonosTotal && onLoadMore != null) {
                        item(key = "playlist_load_more") {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !sonosLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (sonosLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Lädt …")
                                } else {
                                    Text("Weitere Titel laden")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioTab(
    stations: List<RadioStation>,
    loading: Boolean,
    filterQuery: String,
    onPlay: (RadioStation) -> Unit,
    onDelete: (RadioStation) -> Unit,
    onImportSonos: () -> Unit,
    onOpenBrowser: (() -> Unit)?,
    onAddClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onOpenBrowser != null) {
            item(key = "radio_discover_btn") {
                Button(
                    onClick = onOpenBrowser,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Radiosender entdecken")
                }
            }
        }

        item(key = "radio_import_btn") {
            OutlinedButton(
                onClick = onImportSonos,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Sonos TuneIn-Sender importieren")
            }
        }

        if (loading && stations.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (stations.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.Radio,
                    title = if (filterQuery.isNotEmpty()) "Keine passenden Sender" else "Keine Radiosender",
                    message = if (filterQuery.isNotEmpty()) {
                        "Für „$filterQuery“ wurden keine Radiosender gefunden."
                    } else {
                        "Entdecke tausende Webradio-Sender, füge eigene Stream-URLs hinzu oder importiere deine TuneIn-Favoriten aus Sonos."
                    },
                    actionLabel = if (filterQuery.isEmpty()) "Sender hinzufügen" else null,
                    onAction = if (filterQuery.isEmpty()) onAddClick else null,
                )
            }
        } else {
            items(stations, key = { it.id }) { station ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(station) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtworkImage(
                            rawUrl = station.logoUrl,
                            contentDescription = station.name,
                            cornerRadius = 10.dp,
                            fallbackIcon = Icons.Rounded.Radio,
                            modifier = Modifier.size(52.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = station.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                if (station.lastOk == false) {
                                    Icon(
                                        Icons.Rounded.ErrorOutline,
                                        contentDescription = "Stream fehlerhaft",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp),
                                    )
                                } else if (station.lastOk == true) {
                                    Icon(
                                        Icons.Rounded.Verified,
                                        contentDescription = "Stream erreichbar",
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Text(
                                text = when {
                                    station.lastOk == false && !station.lastError.isNullOrBlank() ->
                                        "URL prüfen: ${station.lastError}"
                                    !station.genre.isNullOrBlank() -> station.genre
                                    else -> station.streamUrl
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (station.lastOk == false) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onPlay(station) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Sender abspielen")
                        }
                        IconButton(onClick = { onDelete(station) }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Sender löschen")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AmazonLibraryTab(
    state: MainUiState,
    onLoadRoot: () -> Unit,
    onOpenItem: (MusicItem) -> Unit,
    onPlayItem: (MusicItem, String, Boolean) -> Unit,
    onAddFavorite: (MusicItem) -> Unit,
    onBeginAuth: () -> Unit,
    onCompleteAuth: () -> Unit,
    onLogout: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            AmazonStatusCard(
                status = state.amazonAuth,
                busy = state.amazonAuthBusy,
                onBeginAuth = onBeginAuth,
                onCompleteAuth = onCompleteAuth,
                onLogout = onLogout,
                onOpenPendingUrl = onOpenUrl,
            )
        }
        when {
            state.amazonLibraryLoading -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            state.amazonLibraryError != null -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "Bibliothek nicht verfügbar",
                        message = state.amazonLibraryError,
                        actionLabel = "Erneut laden",
                        onAction = onLoadRoot,
                    )
                }
            }
            state.amazonLibraryItems.isEmpty() -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "Amazon-Bibliothek",
                        message = "Melde dich bei Amazon Music an, um deine Playlists, Alben und Sender zu durchstöbern.",
                        actionLabel = if (state.amazonAuth.authenticated) "Bibliothek laden" else null,
                        onAction = if (state.amazonAuth.authenticated) onLoadRoot else null,
                    )
                }
            }
            else -> {
                items(state.amazonLibraryItems, key = { "${it.service}_${it.id}" }) { item ->
                    MusicItemRow(
                        item = item,
                        onRowClick = {
                            if (item.canEnumerate) onOpenItem(item) else onPlayItem(item, "play_now", false)
                        },
                        onPlayNow = { onPlayItem(item, "play_now", false) },
                        onPlayNext = { onPlayItem(item, "play_next", false) },
                        onAddToQueue = { onPlayItem(item, "add_to_queue", false) },
                        onAddFavorite = { onAddFavorite(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalMusicLibraryTab(
    stack: List<LocalBrowseLevel>,
    onLoadRoot: () -> Unit,
    onOpenItem: (LocalLibraryItem) -> Unit,
    onPop: () -> Unit,
    onPlayItem: (LocalLibraryItem, String) -> Unit,
    onLoadMore: (() -> Unit)?,
) {
    val currentLevel = stack.lastOrNull()
    Column(modifier = Modifier.fillMaxSize()) {
        if (currentLevel != null && stack.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPop, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück")
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = currentLevel.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        when {
            currentLevel == null -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.LibraryMusic,
                        title = "Lokale Musikbibliothek",
                        message = "Durchstöbere deine auf NAS oder Netzwerkfreigaben indexierte Musikbibliothek.",
                        actionLabel = "Bibliothek öffnen",
                        onAction = onLoadRoot,
                    )
                }
            }
            currentLevel.isLoading && currentLevel.items.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            currentLevel.error != null -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = "Musikbibliothek nicht geladen",
                        message = currentLevel.error,
                        actionLabel = "Erneut laden",
                        onAction = onLoadRoot,
                    )
                }
            }
            currentLevel.items.isEmpty() -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = "Keine Einträge",
                        message = "Dieser Ordner enthält keine Titel oder Unterordner.",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(currentLevel.items, key = { it.id }) { item ->
                        LocalLibraryItemRow(
                            item = item,
                            onOpen = { onOpenItem(item) },
                            onPlayNow = { onPlayItem(item, "play_now") },
                            onPlayNext = { onPlayItem(item, "play_next") },
                            onAddToQueue = { onPlayItem(item, "add_to_queue") },
                        )
                    }
                    if (currentLevel.items.size < currentLevel.total && onLoadMore != null) {
                        item(key = "local_lib_load_more") {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !currentLevel.isLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (currentLevel.isLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Lädt …")
                                } else {
                                    Text("Mehr laden")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalLibraryItemRow(
    item: LocalLibraryItem,
    onOpen: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val canPlay = !item.uri.isNullOrBlank() || !item.isContainer

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (item.isContainer) onOpen() else onPlayNow()
            },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                rawUrl = item.albumArtUrl,
                contentDescription = item.title,
                cornerRadius = 10.dp,
                fallbackIcon = if (item.isContainer) Icons.Rounded.Folder else Icons.Rounded.MusicNote,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    item.subtitle?.takeIf { it.isNotBlank() }
                        ?: item.artist?.takeIf { it.isNotBlank() }
                        ?: item.album?.takeIf { it.isNotBlank() },
                    Formatters.formatDuration(item.durationSeconds).takeIf { item.durationSeconds > 0 },
                ).joinToString(" • ").ifBlank { if (item.isContainer) "Ordner" else "Titel" }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.isContainer) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Öffnen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canPlay) {
                IconButton(onClick = onPlayNow, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Sofort abspielen")
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Weitere Optionen")
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Jetzt abspielen") },
                            leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onPlayNow()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Als Nächstes abspielen") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Zur Warteschlange") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteDialog(
    titleHeading: String,
    initialTitle: String,
    initialSubtitle: String,
    initialUri: String,
    initialQuickTile: Boolean,
    showUriField: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (title: String, subtitle: String?, uri: String?, isQuickTile: Boolean) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var subtitle by remember { mutableStateOf(initialSubtitle) }
    var uri by remember { mutableStateOf(initialUri) }
    var isQuickTile by remember { mutableStateOf(initialQuickTile) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleHeading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titel") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("Untertitel (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showUriField) {
                    OutlinedTextField(
                        value = uri,
                        onValueChange = { uri = it },
                        label = { Text("Stream- oder Medien-URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { isQuickTile = !isQuickTile },
                ) {
                    Checkbox(checked = isQuickTile, onCheckedChange = { isQuickTile = it })
                    Icon(Icons.Rounded.PushPin, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Als Schnellstart-Kachel anpinnen")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, subtitle, uri, isQuickTile) },
                enabled = title.isNotBlank(),
            ) {
                Text("Speichern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Abbrechen")
            }
        },
    )
}

@Composable
private fun AddRadioDialog(
    validating: Boolean,
    validationResult: ValidateRadioResponse?,
    onValidate: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, streamUrl: String, genre: String?) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Radiosender hinzufügen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Sendername") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Stream-URL (http/https)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Genre (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { onValidate(url) },
                        enabled = url.isNotBlank() && !validating,
                    ) {
                        Text(if (validating) "Prüft …" else "Stream prüfen")
                    }
                    validationResult?.let { result ->
                        Text(
                            text = if (result.valid) "Stream gültig" else (result.error ?: "Ungültig"),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (result.valid) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .weight(1f),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, url, genre) },
                enabled = name.isNotBlank() && url.isNotBlank(),
            ) {
                Text("Speichern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Abbrechen")
            }
        },
    )
}
