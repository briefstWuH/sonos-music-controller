package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.NfcTagAction
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.system.NfcSonosHelper

private enum class NfcActionCategory(val label: String) {
    FAVORITE("Favorit"),
    RADIO("Radio"),
    SCENE("Szene"),
    PAUSE_ALL("Alle pausieren"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NfcWriteDialog(
    pendingAction: NfcTagAction?,
    favorites: List<FavoriteItem>,
    radioStations: List<RadioStation>,
    scenes: List<SonosScene>,
    onStartWrite: (NfcTagAction) -> Unit,
    onCancelWrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (pendingAction != null) {
        AlertDialog(
            onDismissRequest = onCancelWrite,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Nfc,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
            },
            title = { Text("NFC-Tag bereit zum Beschreiben") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = pendingAction.label.ifBlank { fallbackActionLabel(pendingAction) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Halte jetzt einen beschreibbaren NFC-Tag an die Rückseite deines Smartphones.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = onCancelWrite) {
                    Text("Abbrechen")
                }
            },
        )
        return
    }

    val playableFavorites = remember(favorites) {
        favorites.filter { it.playable }.ifEmpty { favorites }
    }

    var selectedCategory by remember { mutableStateOf(NfcActionCategory.FAVORITE) }
    var selectedFavoriteId by remember(playableFavorites) {
        mutableStateOf(playableFavorites.firstOrNull()?.id)
    }
    var selectedRadioId by remember(radioStations) {
        mutableStateOf(radioStations.firstOrNull()?.id)
    }
    var selectedSceneId by remember(scenes) {
        mutableStateOf(scenes.firstOrNull()?.id)
    }

    val readyAction: NfcTagAction? = when (selectedCategory) {
        NfcActionCategory.FAVORITE -> {
            val fav = playableFavorites.firstOrNull { it.id == selectedFavoriteId }
            fav?.let {
                NfcTagAction(
                    action = NfcSonosHelper.ACTION_PLAY_FAVORITE,
                    targetId = it.id,
                    targetSource = it.source,
                    label = "Favorit: ${it.title}",
                )
            }
        }

        NfcActionCategory.RADIO -> {
            val station = radioStations.firstOrNull { it.id == selectedRadioId }
            station?.let {
                NfcTagAction(
                    action = NfcSonosHelper.ACTION_PLAY_RADIO,
                    targetId = it.id,
                    label = "Radio: ${it.name}",
                )
            }
        }

        NfcActionCategory.SCENE -> {
            val scene = scenes.firstOrNull { it.id == selectedSceneId }
            scene?.let {
                NfcTagAction(
                    action = NfcSonosHelper.ACTION_RUN_SCENE,
                    targetId = it.id,
                    label = "Szene: ${it.name}",
                )
            }
        }

        NfcActionCategory.PAUSE_ALL -> {
            NfcTagAction(
                action = NfcSonosHelper.ACTION_PAUSE_ALL,
                label = "Alle Lautsprecher pausieren",
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Nfc,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text("NFC-Tag beschreiben") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Wähle die Aktion aus, die beim Auflegen des NFC-Tags gestartet werden soll:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NfcActionCategory.entries.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(category.label) },
                        )
                    }
                }

                when (selectedCategory) {
                    NfcActionCategory.FAVORITE -> {
                        if (playableFavorites.isEmpty()) {
                            EmptyCategoryNotice("Keine Favoriten vorhanden. Lege zuerst einen Favoriten an.")
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(playableFavorites, key = { "${it.source}_${it.id}" }) { fav ->
                                    NfcSelectableRow(
                                        title = fav.title,
                                        subtitle = fav.subtitle,
                                        selected = selectedFavoriteId == fav.id,
                                        onClick = { selectedFavoriteId = fav.id },
                                    )
                                }
                            }
                        }
                    }

                    NfcActionCategory.RADIO -> {
                        if (radioStations.isEmpty()) {
                            EmptyCategoryNotice("Keine Radiosender vorhanden. Speichere zuerst einen Sender.")
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(radioStations, key = { it.id }) { station ->
                                    NfcSelectableRow(
                                        title = station.name,
                                        subtitle = station.genre,
                                        selected = selectedRadioId == station.id,
                                        onClick = { selectedRadioId = station.id },
                                    )
                                }
                            }
                        }
                    }

                    NfcActionCategory.SCENE -> {
                        if (scenes.isEmpty()) {
                            EmptyCategoryNotice("Keine Szenen vorhanden. Erstelle zuerst eine Szene auf der Startseite.")
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                items(scenes, key = { it.id }) { scene ->
                                    NfcSelectableRow(
                                        title = scene.name,
                                        subtitle = scene.sourceTitle,
                                        selected = selectedSceneId == scene.id,
                                        onClick = { selectedSceneId = scene.id },
                                    )
                                }
                            }
                        }
                    }

                    NfcActionCategory.PAUSE_ALL -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Text(
                                text = "Pausiert alle laufenden Sonos-Lautsprecher im Haushalt, sobald das Smartphone an den NFC-Tag gehalten wird.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { readyAction?.let(onStartWrite) },
                enabled = readyAction != null,
            ) {
                Text("Auf Tag schreiben")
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
private fun NfcSelectableRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyCategoryNotice(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    }
}

private fun fallbackActionLabel(action: NfcTagAction): String {
    return when (action.action) {
        NfcSonosHelper.ACTION_PLAY_FAVORITE -> "Favorit abspielen"
        NfcSonosHelper.ACTION_PLAY_RADIO -> "Radiosender abspielen"
        NfcSonosHelper.ACTION_RUN_SCENE -> "Szene ausführen"
        NfcSonosHelper.ACTION_PAUSE_ALL -> "Alle Lautsprecher pausieren"
        else -> "Sonos-Aktion"
    }
}
