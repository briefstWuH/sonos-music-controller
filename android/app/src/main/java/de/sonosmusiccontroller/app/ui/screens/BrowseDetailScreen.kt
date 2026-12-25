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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.ui.components.ArtworkImage
import de.sonosmusiccontroller.app.ui.components.EmptyStateCard
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.BrowseLevel

@Composable
fun BrowseDetailScreen(
    level: BrowseLevel,
    onBack: () -> Unit,
    onOpenContainer: (MusicItem) -> Unit,
    onPlayItem: (MusicItem, String, Boolean) -> Unit,
    onAddFavorite: (MusicItem) -> Unit,
    modifier: Modifier = Modifier,
    onPlayTrackInContext: ((MusicItem, MusicItem) -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
) {
    val isPlayableContainer = level.canPlay &&
        (level.itemType.equals("playlist", ignoreCase = true) ||
            level.itemType.equals("album", ignoreCase = true))
    val playableParent = remember(level) {
        MusicItem(
            id = level.itemId,
            itemType = level.itemType,
            title = level.title,
            service = level.service,
            canPlay = level.canPlay,
            canEnumerate = true,
        )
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
            Text(
                text = level.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (level.items.isNotEmpty() && !level.isLoading && isPlayableContainer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { onPlayItem(playableParent, "play_now", false) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Abspielen")
                }
                OutlinedButton(
                    onClick = { onPlayItem(playableParent, "play_now", true) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Zufall")
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        when {
            level.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            level.error != null -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = "Inhalt nicht geladen",
                        message = level.error,
                    )
                }
            }
            level.items.isEmpty() -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FolderOpen,
                        title = "Keine Einträge",
                        message = "Dieser Bereich enthält aktuell keine Titel oder Ordner.",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(level.items, key = { "${it.service}_${it.id}" }) { item ->
                        val playNowAction: () -> Unit = {
                            if (isPlayableContainer &&
                                !item.canEnumerate &&
                                onPlayTrackInContext != null
                            ) {
                                onPlayTrackInContext(item, playableParent)
                            } else {
                                onPlayItem(item, "play_now", false)
                            }
                        }
                        MusicItemRow(
                            item = item,
                            onRowClick = {
                                if (item.canEnumerate) onOpenContainer(item) else playNowAction()
                            },
                            onPlayNow = playNowAction,
                            onPlayNext = { onPlayItem(item, "play_next", false) },
                            onAddToQueue = { onPlayItem(item, "add_to_queue", false) },
                            onAddFavorite = { onAddFavorite(item) },
                        )
                    }
                    if (level.hasMore && onLoadMore != null) {
                        item(key = "browse_load_more") {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !level.isLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (level.isLoadingMore) {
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
fun MusicItemRow(
    item: MusicItem,
    onRowClick: () -> Unit,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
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
                modifier = Modifier.size(54.dp),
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
                    item.subtitle?.takeIf { it.isNotBlank() } ?: item.artist?.takeIf { it.isNotBlank() },
                    Formatters.itemTypeLabel(item.itemType),
                    item.durationSeconds?.takeIf { it > 0 }?.let(Formatters::formatDuration),
                ).joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.canEnumerate) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Öffnen",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (item.canPlay) {
                IconButton(onClick = onPlayNow, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Sofort abspielen")
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Weitere Optionen")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (item.canPlay) {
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
                    DropdownMenuItem(
                        text = { Text("Zu Favoriten") },
                        leadingIcon = { Icon(Icons.Rounded.FavoriteBorder, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onAddFavorite()
                        },
                    )
                }
            }
        }
    }
}
