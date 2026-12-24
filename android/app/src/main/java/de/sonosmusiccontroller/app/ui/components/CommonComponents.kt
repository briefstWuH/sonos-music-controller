package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.DeviceInfo

@Composable
fun ArtworkImage(
    rawUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    fallbackIcon: ImageVector = Icons.Rounded.MusicNote,
) {
    val resolvedUrl = rawUrl?.trim()?.takeIf { it.isNotEmpty() }
    val shape = RoundedCornerShape(cornerRadius)
    if (resolvedUrl == null) {
        ArtworkPlaceholder(modifier = modifier.clip(shape), icon = fallbackIcon)
    } else {
        SubcomposeAsyncImage(
            model = resolvedUrl,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
            loading = { ArtworkPlaceholder(Modifier.fillMaxSize(), fallbackIcon) },
            error = { ArtworkPlaceholder(Modifier.fillMaxSize(), fallbackIcon) },
        )
    }
}

@Composable
private fun ArtworkPlaceholder(
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Album,
) {
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.surfaceVariant,
                )
            )
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(14.dp))
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun SpeakerSelectorRow(
    devices: List<DeviceInfo>,
    selectedDeviceId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (devices.isEmpty()) return
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(devices, key = { it.id }) { device ->
            val selected = device.id == selectedDeviceId
            FilterChip(
                selected = selected,
                onClick = { onSelect(device.id) },
                label = {
                    Text(
                        text = if (device.online) device.name else "${device.name} (offline)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (selected) Icons.Rounded.Check else Icons.Rounded.Speaker,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}

@Composable
fun VolumeControlRow(
    volume: Int,
    muted: Boolean,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    var dragging by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(volume.coerceIn(0, 100).toFloat()) }
    if (!dragging) {
        sliderValue = volume.coerceIn(0, 100).toFloat()
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleMute,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (muted || volume == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (muted) "Ton einschalten" else "Stummschalten",
                    tint = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    sliderValue = it
                },
                onValueChangeFinished = {
                    dragging = false
                    onVolumeChange(sliderValue.toInt())
                },
                valueRange = 0f..100f,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${sliderValue.toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .width(44.dp)
                    .padding(end = 4.dp),
            )
        }
    }
}

@Composable
fun AmazonStatusCard(
    status: AmazonAuthStatus,
    busy: Boolean,
    onBeginAuth: () -> Unit,
    onCompleteAuth: () -> Unit,
    onLogout: () -> Unit,
    onOpenPendingUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val containerColor = when {
        status.authenticated -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        status.pending -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = if (status.authenticated) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = if (status.authenticated) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            status.authenticated -> "Amazon Music verbunden"
                            status.pending -> "Verknüpfung läuft …"
                            else -> "Amazon Music nicht verbunden"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            status.authenticated -> "Suche und Bibliothek stehen bereit."
                            status.pending && !status.linkCode.isNullOrBlank() -> "Code im Browser bestätigen: ${status.linkCode}"
                            status.pending -> "Im Browser anmelden und anschließend bestätigen."
                            else -> "Verknüpfe dein Konto bequem im Browser."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Schließen",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    status.authenticated -> {
                        OutlinedButton(onClick = onBeginAuth, enabled = !busy) {
                            Text("Neu verbinden")
                        }
                        TextButton(onClick = onLogout, enabled = !busy) {
                            Text("Trennen")
                        }
                    }
                    status.pending -> {
                        Button(onClick = onCompleteAuth, enabled = !busy) {
                            Text("Verknüpfung abschließen")
                        }
                        val regUrl = status.regUrl
                        if (!regUrl.isNullOrBlank()) {
                            OutlinedButton(onClick = { onOpenPendingUrl(regUrl) }, enabled = !busy) {
                                Text("Browser öffnen")
                            }
                        }
                    }
                    else -> {
                        Button(onClick = onBeginAuth, enabled = !busy) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Mit Amazon Music verbinden")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AmazonAuthPromptDialog(
    status: AmazonAuthStatus,
    busy: Boolean,
    onBeginAuth: () -> Unit,
    onCompleteAuth: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
        title = { Text("Amazon Music anmelden") },
        text = {
            Text(
                if (status.pending) {
                    "Bitte bestätige die Anmeldung im Browser und tippe danach auf „Verknüpfung abschließen“."
                } else {
                    "Für die Suche und Wiedergabe von Amazon Music ist eine Anmeldung erforderlich. Du kannst die Verknüpfung direkt im Browser starten."
                }
            )
        },
        confirmButton = {
            if (status.pending) {
                Button(onClick = onCompleteAuth, enabled = !busy) {
                    Text("Verknüpfung abschließen")
                }
            } else {
                Button(onClick = onBeginAuth, enabled = !busy) {
                    Text("Im Browser verbinden")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Später")
            }
        },
    )
}

@Composable
fun ClickableBadge(
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
