package de.sonosmusiccontroller.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GroupWork
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.AudioInputInfo
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.ui.components.ArtworkImage
import de.sonosmusiccontroller.app.ui.components.ClickableBadge
import de.sonosmusiccontroller.app.ui.components.SectionHeader
import de.sonosmusiccontroller.app.ui.components.SpeakerSelectorRow
import de.sonosmusiccontroller.app.ui.components.VolumeControlRow
import de.sonosmusiccontroller.app.ui.components.sceneIconForName
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.MainUiState

@Composable
fun HomeScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onDiscover: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onPlayFavorite: (FavoriteItem) -> Unit,
    onPlayRecent: (RecentPlayItem) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    modifier: Modifier = Modifier,
    onPauseAll: (() -> Unit)? = null,
    onStartPartyMode: (() -> Unit)? = null,
    onUngroupAll: (() -> Unit)? = null,
    onOpenAlarms: (() -> Unit)? = null,
    onRunScene: ((SonosScene) -> Unit)? = null,
    onAddScene: (() -> Unit)? = null,
    onEditScene: ((SonosScene) -> Unit)? = null,
    onPlayAudioInput: ((AudioInputInfo) -> Unit)? = null,
) {
    val status = state.activeStatus
    val onlineCount = state.devices.count { it.online }
    val hasHouseholdActions = onlineCount >= 1 && (
        onPauseAll != null ||
            (onStartPartyMode != null && onlineCount >= 2) ||
            (onUngroupAll != null && state.groups.isNotEmpty()) ||
            onOpenAlarms != null
        )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Sonos Musik",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(
                                    color = if (state.pollingActive) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape,
                                )
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                state.devices.isEmpty() -> "Noch keine Box eingerichtet"
                                state.pollingActive -> "Direkt im WLAN verbunden"
                                else -> "Bereit"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row {
                    if (state.isRefreshing) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Aktualisieren")
                        }
                    }
                    IconButton(onClick = onOpenSoundSettings, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Equalizer, contentDescription = "Klang")
                    }
                }
            }
        }

        // Direct speaker onboarding when no speakers configured yet
        if (state.devices.isEmpty() && !state.isInitializing) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speaker,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Sonos-Lautsprecher einrichten",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Diese App steuert deine Sonos-Boxen direkt über dein WLAN – ganz ohne zusätzlichen Server. Füge eine Box per IP hinzu oder starte die Suche im Heimnetz.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = onOpenDevices,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Box per IP hinzufügen")
                            }
                            OutlinedButton(
                                onClick = onDiscover,
                                enabled = !state.isDiscovering,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.isDiscovering) "Sucht …" else "Im WLAN suchen")
                            }
                        }
                    }
                }
            }
        }

        // Active speaker picker
        if (state.devices.isNotEmpty()) {
            item {
                SpeakerSelectorRow(
                    devices = state.devices,
                    selectedDeviceId = state.selectedDeviceId,
                    onSelect = onSelectDevice,
                )
            }
        }

        // Haushalts-Schnellaktionen
        if (hasHouseholdActions) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onPauseAll != null) {
                        item(key = "household_pause_all") {
                            AssistChip(
                                onClick = onPauseAll,
                                enabled = !state.householdActionBusy,
                                label = { Text("Alle pausieren") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.PauseCircle,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (onStartPartyMode != null && onlineCount >= 2) {
                        item(key = "household_party_mode") {
                            AssistChip(
                                onClick = onStartPartyMode,
                                enabled = !state.householdActionBusy,
                                label = { Text("Überall abspielen") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.GroupWork,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (onUngroupAll != null && state.groups.isNotEmpty()) {
                        item(key = "household_ungroup_all") {
                            AssistChip(
                                onClick = onUngroupAll,
                                enabled = !state.householdActionBusy,
                                label = { Text("Alle trennen") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.LinkOff,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (onOpenAlarms != null) {
                        item(key = "household_alarms") {
                            AssistChip(
                                onClick = onOpenAlarms,
                                label = { Text("Wecker") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Alarm,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // Hero Now-Playing Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clickable(enabled = status != null, onClick = onOpenNowPlaying),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                                    MaterialTheme.colorScheme.surfaceContainer,
                                )
                            )
                        )
                        .padding(18.dp),
                ) {
                    val track = status?.currentTrack
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkImage(
                                rawUrl = track?.albumArtUrl,
                                contentDescription = track?.title,
                                cornerRadius = 16.dp,
                                modifier = Modifier.size(92.dp),
                            )
                            Spacer(Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ClickableBadge(
                                        text = status?.roomName?.ifBlank { "Sonos" } ?: "Kein Raum",
                                    )
                                    if (track != null) {
                                        ClickableBadge(text = Formatters.sourceLabel(track.source))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = track?.title?.takeIf { it.isNotBlank() }
                                        ?: "Gerade läuft nichts",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(
                                        track?.artist?.takeIf { it.isNotBlank() },
                                        track?.album?.takeIf { it.isNotBlank() },
                                    ).joinToString(" • ").ifBlank {
                                        if (status?.online == false) "Lautsprecher offline" else "Tippe auf einen Favoriten oder starte eine Suche"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalIconButton(
                                onClick = onPrevious,
                                enabled = status != null,
                                modifier = Modifier.size(50.dp),
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Zurück")
                            }
                            FilledIconButton(
                                onClick = onTogglePlayPause,
                                enabled = status != null,
                                shape = CircleShape,
                                modifier = Modifier.size(62.dp),
                            ) {
                                Icon(
                                    imageVector = if (status?.isPlaying == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (status?.isPlaying == true) "Pause" else "Abspielen",
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                            FilledTonalIconButton(
                                onClick = onNext,
                                enabled = status != null,
                                modifier = Modifier.size(50.dp),
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Weiter")
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        VolumeControlRow(
                            volume = status?.volume ?: 0,
                            muted = status?.mute ?: false,
                            onVolumeChange = onVolumeChange,
                            onToggleMute = onToggleMute,
                        )
                    }
                }
            }
        }

        // Szenen-Sektion
        if (state.scenes.isNotEmpty() || onAddScene != null) {
            item {
                Column {
                    SectionHeader(
                        title = "Szenen",
                        actionLabel = if (onAddScene != null) "Neu" else null,
                        onAction = onAddScene,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (state.scenes.isNotEmpty()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(state.scenes, key = { it.id }) { scene ->
                                SceneQuickCard(
                                    scene = scene,
                                    onRun = { onRunScene?.invoke(scene) },
                                    onEdit = onEditScene?.let { cb -> { cb(scene) } },
                                )
                            }
                        }
                    } else if (onAddScene != null) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                            AssistChip(
                                onClick = onAddScene,
                                label = { Text("Erste Szene anlegen") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // Eingangsquellen (Line-In)
        if (state.audioInputs.isNotEmpty()) {
            item {
                Column {
                    SectionHeader(
                        title = "Eingangsquellen",
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(state.audioInputs, key = { "${it.deviceId}_${it.streamUri}" }) { input ->
                            AssistChip(
                                onClick = { onPlayAudioInput?.invoke(input) },
                                enabled = onPlayAudioInput != null,
                                label = { Text("${input.roomName}: ${input.inputName}") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Input,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // Schnellstart-Kacheln grid
        if (state.quickTiles.isNotEmpty()) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    SectionHeader(
                        title = "Schnellstart",
                        actionLabel = "Alle",
                        onAction = onOpenLibrary,
                    )
                    Spacer(Modifier.height(10.dp))
                    val tiles = state.quickTiles.take(6)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        tiles.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { tile ->
                                    QuickTileCard(
                                        favorite = tile,
                                        onClick = { onPlayFavorite(tile) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Favoriten horizontal row
        if (state.allFavorites.isNotEmpty()) {
            item {
                Column {
                    SectionHeader(
                        title = "Favoriten",
                        actionLabel = "Bibliothek",
                        onAction = onOpenLibrary,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.allFavorites.take(15), key = { "${it.source}_${it.id}" }) { fav ->
                            Column(
                                modifier = Modifier
                                    .width(128.dp)
                                    .clickable { onPlayFavorite(fav) },
                            ) {
                                ArtworkImage(
                                    rawUrl = fav.albumArtUrl,
                                    contentDescription = fav.title,
                                    cornerRadius = 16.dp,
                                    modifier = Modifier.size(128.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = fav.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = fav.subtitle?.ifBlank { null }
                                        ?: if (fav.source == "sonos") "Sonos-Favorit" else "Eigener Favorit",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Zuletzt abgespielt
        if (state.recentPlays.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Zuletzt abgespielt",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            items(state.recentPlays.take(10), key = { it.id }) { item ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable { onPlayRecent(item) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtworkImage(
                            rawUrl = item.albumArtUrl,
                            contentDescription = item.title,
                            cornerRadius = 10.dp,
                            fallbackIcon = Icons.Rounded.History,
                            modifier = Modifier.size(50.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.subtitle?.ifBlank { null } ?: Formatters.sourceLabel(item.service ?: item.kind),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onPlayRecent(item) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Erneut abspielen")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTileCard(
    favorite: FavoriteItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                rawUrl = favorite.albumArtUrl,
                contentDescription = favorite.title,
                cornerRadius = 12.dp,
                modifier = Modifier.size(62.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = favorite.title,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SceneQuickCard(
    scene: SonosScene,
    onRun: () -> Unit,
    onEdit: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .width(164.dp)
            .clip(shape)
            .combinedClickable(
                onClick = onRun,
                onLongClick = onEdit,
            ),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = sceneIconForName(scene.iconName),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (onEdit != null) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Szene bearbeiten",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = scene.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatSceneSubtitle(scene),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatSceneSubtitle(scene: SonosScene): String {
    val roomPart = when (val count = scene.targetDeviceIds.size) {
        0 -> "Aktiver Raum"
        1 -> "1 Raum"
        else -> "$count Räume"
    }
    val sourcePart = when (scene.sourceKind.lowercase()) {
        "pause" -> "Pause"
        "favorite" -> scene.sourceTitle?.takeIf { it.isNotBlank() } ?: "Favorit"
        "radio" -> scene.sourceTitle?.takeIf { it.isNotBlank() } ?: "Radio"
        "sonos_playlist" -> scene.sourceTitle?.takeIf { it.isNotBlank() } ?: "Sonos-Playlist"
        "local_playlist" -> scene.sourceTitle?.takeIf { it.isNotBlank() } ?: "Playlist"
        else -> null
    }
    return listOfNotNull(roomPart, sourcePart).joinToString(" • ")
}
