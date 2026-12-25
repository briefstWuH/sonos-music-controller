package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.ui.format.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    status: DeviceStatus,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleCrossfade: () -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onOpenSoundSettings: () -> Unit,
    devices: List<DeviceInfo> = emptyList(),
    onSelectDevice: ((String) -> Unit)? = null,
    isFavorited: Boolean = false,
    onSaveFavorite: (() -> Unit)? = null,
    onOpenQueue: (() -> Unit)? = null,
    onSetSleepTimerEndOfTrack: (() -> Unit)? = null,
    onRampVolumeDown: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val track = status.currentTrack
    val duration = (track?.durationSeconds ?: 0).coerceAtLeast(0)
    val canSeek = track?.canSeek == true && duration > 0
    val hasTrack = track != null && track.title.isNotBlank()

    var isSeeking by remember { mutableStateOf(false) }
    var seekPos by remember {
        mutableFloatStateOf((track?.positionSeconds ?: 0).coerceIn(0, duration.coerceAtLeast(1)).toFloat())
    }
    if (!isSeeking) {
        seekPos = (track?.positionSeconds ?: 0).coerceIn(0, duration.coerceAtLeast(1)).toFloat()
    }
    var sleepMenuExpanded by remember { mutableStateOf(false) }
    var customSleepDialogOpen by remember { mutableStateOf(false) }
    var roomMenuExpanded by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Schließen")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (devices.size >= 2 && onSelectDevice != null) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { roomMenuExpanded = true }
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = status.roomName.ifBlank { "Sonos" },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Raum wechseln",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = roomMenuExpanded,
                                onDismissRequest = { roomMenuExpanded = false },
                            ) {
                                devices.forEach { device ->
                                    val isCurrent = device.id == status.deviceId
                                    val label = device.name.ifBlank { device.ipAddress } +
                                        if (!device.online) " (Offline)" else ""
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        leadingIcon = if (isCurrent) {
                                            {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            roomMenuExpanded = false
                                            onSelectDevice(device.id)
                                        },
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = status.roomName.ifBlank { "Sonos" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    ClickableBadge(text = Formatters.sourceLabel(track?.source))
                }
                IconButton(onClick = onOpenSoundSettings, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Equalizer, contentDescription = "Klangsteuerung")
                }
            }

            Spacer(Modifier.height(16.dp))

            ArtworkImage(
                rawUrl = track?.albumArtUrl,
                contentDescription = track?.title,
                cornerRadius = 24.dp,
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .aspectRatio(1f),
            )

            Spacer(Modifier.height(22.dp))

            Text(
                text = track?.title?.takeIf { it.isNotBlank() } ?: "Nichts wird abgespielt",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val subtitleText = listOfNotNull(
                track?.artist?.takeIf { it.isNotBlank() },
                track?.album?.takeIf { it.isNotBlank() },
            ).joinToString(" • ").ifBlank {
                when {
                    track == null || track.title.isBlank() -> "Wähle Musik oder einen Sender aus"
                    track.source == "radio" -> "Live-Radio"
                    else -> status.roomName.ifBlank { "Sonos" }
                }
            }
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (onSaveFavorite != null || onOpenQueue != null || onRampVolumeDown != null) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onSaveFavorite != null) {
                        IconButton(
                            onClick = onSaveFavorite,
                            enabled = hasTrack,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = if (isFavorited) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (isFavorited) "Als Favorit gespeichert" else "Als Favorit speichern",
                                tint = if (isFavorited && hasTrack) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    LocalContentColor.current
                                },
                            )
                        }
                    }
                    if (onOpenQueue != null) {
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = "Warteschlange öffnen",
                            )
                        }
                    }
                    if (onRampVolumeDown != null) {
                        IconButton(
                            onClick = onRampVolumeDown,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeDown,
                                contentDescription = "Sanft leiser",
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (duration > 0 || canSeek) {
                Slider(
                    value = if (duration > 0) seekPos.coerceIn(0f, duration.toFloat()) else 0f,
                    onValueChange = {
                        if (canSeek) {
                            isSeeking = true
                            seekPos = it
                        }
                    },
                    onValueChangeFinished = {
                        if (canSeek) {
                            isSeeking = false
                            onSeek(seekPos.toInt())
                        }
                    },
                    enabled = canSeek,
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = Formatters.formatDuration(seekPos.toInt()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (duration > 0) {
                            Formatters.formatRemaining((duration - seekPos.toInt()).coerceAtLeast(0))
                        } else {
                            "Live"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (track != null && track.title.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "LIVE",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (seekPos.toInt() > 0) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = Formatters.formatDuration(seekPos.toInt()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaybackModeIconButton(
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = "Zufallswiedergabe",
                    active = status.shuffle,
                    activeStateLabel = "An",
                    onClick = onToggleShuffle,
                )
                FilledTonalIconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Vorheriger Titel",
                        modifier = Modifier.size(30.dp),
                    )
                }
                FilledIconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(72.dp),
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = if (status.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (status.isPlaying) "Pause" else "Abspielen",
                        modifier = Modifier.size(38.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onNext,
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Nächster Titel",
                        modifier = Modifier.size(30.dp),
                    )
                }
                val repeatMode = status.repeat.uppercase()
                val repeatIcon = if (repeatMode == "ONE") {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                }
                val repeatActive = repeatMode != "OFF"
                val repeatStateLabel = if (repeatMode == "ONE") "Ein Titel" else "Alle"
                PlaybackModeIconButton(
                    icon = repeatIcon,
                    contentDescription = "Wiederholen",
                    active = repeatActive,
                    activeStateLabel = repeatStateLabel,
                    onClick = onCycleRepeat,
                )
            }

            Spacer(Modifier.height(14.dp))

            VolumeControlRow(
                volume = status.volume,
                muted = status.mute,
                onVolumeChange = onVolumeChange,
                onToggleMute = onToggleMute,
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onStop,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Stopp")
                }

                OutlinedButton(onClick = onToggleCrossfade) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (status.crossfade) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (status.crossfade) "Überblenden: An" else "Überblenden")
                }

                Box {
                    OutlinedButton(onClick = { sleepMenuExpanded = true }) {
                        Icon(
                            Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = if ((status.sleepTimerSeconds ?: 0) > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(Formatters.formatSleepTimer(status.sleepTimerSeconds))
                    }
                    DropdownMenu(
                        expanded = sleepMenuExpanded,
                        onDismissRequest = { sleepMenuExpanded = false },
                    ) {
                        listOf(
                            null to "Aus",
                            900 to "15 Minuten",
                            1800 to "30 Minuten",
                            2700 to "45 Minuten",
                            3600 to "60 Minuten",
                            5400 to "90 Minuten",
                        ).forEach { (seconds, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    sleepMenuExpanded = false
                                    onSetSleepTimer(seconds)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Nach diesem Titel") },
                            enabled = duration > 0 && onSetSleepTimerEndOfTrack != null,
                            onClick = {
                                sleepMenuExpanded = false
                                onSetSleepTimerEndOfTrack?.invoke()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Eigene Dauer …") },
                            onClick = {
                                sleepMenuExpanded = false
                                customSleepDialogOpen = true
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (customSleepDialogOpen) {
        val initialMinutes = ((status.sleepTimerSeconds ?: 0) / 60).takeIf { it in 1..480 } ?: 30
        CustomSleepTimerDialog(
            initialMinutes = initialMinutes,
            onDismiss = { customSleepDialogOpen = false },
            onConfirm = { minutes ->
                customSleepDialogOpen = false
                onSetSleepTimer(minutes * 60)
            },
        )
    }
}

@Composable
private fun CustomSleepTimerDialog(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var minutesText by remember(initialMinutes) { mutableStateOf(initialMinutes.toString()) }
    val parsedMinutes = minutesText.trim().toIntOrNull()
    val isValid = parsedMinutes != null && parsedMinutes in 1..480

    fun adjustMinutes(delta: Int) {
        val base = parsedMinutes ?: initialMinutes
        minutesText = (base + delta).coerceIn(1, 480).toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eigener Sleep-Timer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = minutesText,
                    onValueChange = { input ->
                        if (input.length <= 3 && input.all { it.isDigit() }) {
                            minutesText = input
                        }
                    },
                    label = { Text("Dauer in Minuten (1–480)") },
                    singleLine = true,
                    isError = minutesText.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { adjustMinutes(-5) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("-5")
                    }
                    OutlinedButton(
                        onClick = { adjustMinutes(5) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("+5")
                    }
                    OutlinedButton(
                        onClick = { adjustMinutes(15) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("+15")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedMinutes?.let(onConfirm) },
                enabled = isValid,
            ) {
                Text("Übernehmen")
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
private fun PlaybackModeIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeStateLabel: String,
    onClick: () -> Unit,
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val containerColor = if (active) accentColor.copy(alpha = 0.20f) else Color.Transparent
    val borderModifier = if (active) {
        Modifier.border(width = 1.5.dp, color = accentColor, shape = CircleShape)
    } else {
        Modifier
    }

    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = containerColor,
            contentColor = if (active) accentColor else inactiveColor,
        ),
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .then(borderModifier)
            .semantics {
                stateDescription = if (active) activeStateLabel else "Aus"
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) accentColor else inactiveColor,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(24.dp),
            )
            if (active) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                        .size(4.dp)
                        .background(color = accentColor, shape = CircleShape),
                )
            }
        }
    }
}
