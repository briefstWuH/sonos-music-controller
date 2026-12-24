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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalTrack
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.ui.components.AmazonStatusCard
import de.sonosmusiccontroller.app.ui.components.ArtworkImage
import de.sonosmusiccontroller.app.ui.components.EmptyStateCard
import de.sonosmusiccontroller.app.ui.format.Formatters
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
    onRefreshLocal: (String) -> Unit,
    onScanLocal: () -> Unit,
    onPlayLocal: (LocalTrack, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = listOf("Sonos", "Favoriten", "Radio", "Amazon", "Lokal")
    var selectedTab by remember { mutableIntStateOf(0) }
    var showCreateFavDialog by remember { mutableStateOf(false) }
    var editingFavorite by remember { mutableStateOf<FavoriteItem?>(null) }
    var showCreateRadioDialog by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab) {
        when (selectedTab) {
            3 -> if (state.amazonLibraryItems.isEmpty() && state.amazonAuth.authenticated) onLoadAmazonRoot()
            4 -> if (state.localTracks.isEmpty()) onRefreshLocal(state.localQuery)
        }
    }

    val activeBrowseLevel = state.browseStack.lastOrNull()
    if (selectedTab == 3 && activeBrowseLevel != null) {
        BrowseDetailScreen(
            level = activeBrowseLevel,
            backendUrl = state.preferences.backendUrl,
            onBack = onPopBrowse,
            onOpenContainer = onOpenBrowseItem,
            onPlayItem = onPlayMusicItem,
            onAddFavorite = onAddMusicItemFavorite,
            modifier = modifier,
        )
        return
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
                IconButton(
                    onClick = {
                        when (selectedTab) {
                            0, 1 -> onRefreshFavorites()
                            2 -> onRefreshRadio()
                            3 -> onLoadAmazonRoot()
                            4 -> onRefreshLocal(state.localQuery)
                        }
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Aktualisieren")
                }
            }

            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 12.dp,
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) },
                    )
                }
            }

            when (selectedTab) {
                0 -> FavoritesListTab(
                    favorites = state.sonosFavorites,
                    backendUrl = state.preferences.backendUrl,
                    loading = state.favoritesLoading,
                    isCustom = false,
                    emptyTitle = "Keine Sonos-Favoriten",
                    emptyMessage = "In der Sonos-App gespeicherte Favoriten erscheinen hier automatisch.",
                    onPlay = onPlayFavorite,
                    onEdit = {},
                    onTogglePin = {},
                    onDelete = {},
                )
                1 -> FavoritesListTab(
                    favorites = state.customFavorites,
                    backendUrl = state.preferences.backendUrl,
                    loading = state.favoritesLoading,
                    isCustom = true,
                    emptyTitle = "Noch keine eigenen Favoriten",
                    emptyMessage = "Speichere Titel, Playlists oder Streams und pinne sie als Schnellstart-Kachel.",
                    onPlay = onPlayFavorite,
                    onEdit = { editingFavorite = it },
                    onTogglePin = onToggleQuickTile,
                    onDelete = { onDeleteFavorite(it.id) },
                )
                2 -> RadioTab(
                    stations = state.radioStations,
                    backendUrl = state.preferences.backendUrl,
                    loading = state.radioLoading,
                    onPlay = onPlayRadio,
                    onDelete = { onDeleteRadio(it.id) },
                    onImportSonos = onImportSonosRadio,
                    onAddClick = {
                        onClearRadioValidation()
                        showCreateRadioDialog = true
                    },
                )
                3 -> AmazonLibraryTab(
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
                4 -> LocalMediaTab(
                    state = state,
                    onSearch = onRefreshLocal,
                    onScan = onScanLocal,
                    onPlay = onPlayLocal,
                )
            }
        }

        if (selectedTab == 1) {
            FloatingActionButton(
                onClick = { showCreateFavDialog = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 92.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Favorit hinzufügen")
            }
        } else if (selectedTab == 2) {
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
}

@Composable
private fun FavoritesListTab(
    favorites: List<FavoriteItem>,
    backendUrl: String,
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
                                backendUrl = backendUrl,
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
private fun RadioTab(
    stations: List<RadioStation>,
    backendUrl: String,
    loading: Boolean,
    onPlay: (RadioStation) -> Unit,
    onDelete: (RadioStation) -> Unit,
    onImportSonos: () -> Unit,
    onAddClick: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onImportSonos,
                    enabled = !loading,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sonos-Sender importieren")
                }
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
                    title = "Keine Radiosender",
                    message = "Füge eigene Stream-URLs hinzu oder importiere deine TuneIn-Favoriten aus Sonos.",
                    actionLabel = "Sender hinzufügen",
                    onAction = onAddClick,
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
                            backendUrl = backendUrl,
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
                        backendUrl = state.preferences.backendUrl,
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
private fun LocalMediaTab(
    state: MainUiState,
    onSearch: (String) -> Unit,
    onScan: () -> Unit,
    onPlay: (LocalTrack, String) -> Unit,
) {
    var query by remember(state.localQuery) { mutableStateOf(state.localQuery) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Lokale Titel filtern …") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onScan, enabled = !state.localScanning) {
                    Text(if (state.localScanning) "Prüft …" else "Scannen")
                }
            }
        }

        when {
            !state.localMediaEnabled && state.localTracks.isEmpty() && !state.localLoading -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.MusicNote,
                        title = "Lokale Musik deaktiviert",
                        message = "Im Backend ist derzeit kein lokaler Musikordner aktiviert.",
                    )
                }
            }
            state.localLoading && state.localTracks.isEmpty() -> {
                item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
            state.localTracks.isEmpty() -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.MusicNote,
                        title = "Keine lokalen Titel gefunden",
                        message = "Starte einen Scan, um Musikdateien vom Server zu indizieren.",
                        actionLabel = "Jetzt scannen",
                        onAction = onScan,
                    )
                }
            }
            else -> {
                items(state.localTracks, key = { it.id }) { track ->
                    var menuOpen by remember { mutableStateOf(false) }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlay(track, "play_now") },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkImage(
                                rawUrl = track.coverUrl,
                                backendUrl = state.preferences.backendUrl,
                                contentDescription = track.title,
                                cornerRadius = 10.dp,
                                modifier = Modifier.size(50.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        track.artist.ifBlank { null },
                                        track.format.uppercase().ifBlank { null },
                                        Formatters.formatDuration(track.durationSeconds).takeIf { track.durationSeconds > 0 },
                                        Formatters.formatFileSize(track.sizeBytes).takeIf { track.sizeBytes > 0 },
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onPlay(track, "play_now") }, modifier = Modifier.size(44.dp)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Abspielen")
                            }
                            Box {
                                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Optionen")
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Jetzt abspielen") },
                                        onClick = {
                                            menuOpen = false
                                            onPlay(track, "play_now")
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Als Nächstes") },
                                        onClick = {
                                            menuOpen = false
                                            onPlay(track, "play_next")
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Zur Warteschlange") },
                                        onClick = {
                                            menuOpen = false
                                            onPlay(track, "add_to_queue")
                                        },
                                    )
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
    validationResult: de.sonosmusiccontroller.app.data.model.ValidateRadioResponse?,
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
