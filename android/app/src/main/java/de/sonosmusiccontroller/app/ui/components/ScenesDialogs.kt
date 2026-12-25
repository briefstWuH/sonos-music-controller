package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.data.model.SonosScene
import java.util.UUID
import kotlin.math.roundToInt

fun sceneIconForName(name: String): ImageVector = when (name.trim().lowercase()) {
    "morning" -> Icons.Rounded.WbSunny
    "night" -> Icons.Rounded.Bedtime
    "party" -> Icons.Rounded.Celebration
    "radio" -> Icons.Rounded.Radio
    "focus" -> Icons.Rounded.CenterFocusStrong
    else -> Icons.Rounded.MusicNote
}

private val SCENE_ICON_OPTIONS = listOf(
    "music" to "Musik",
    "morning" to "Morgen",
    "night" to "Abend",
    "party" to "Party",
    "radio" to "Radio",
    "focus" to "Fokus",
)

private val SCENE_SOURCE_OPTIONS = listOf(
    "keep" to "Beibehalten",
    "pause" to "Pausieren",
    "favorite" to "Favorit",
    "radio" to "Radio",
    "sonos_playlist" to "Sonos-Playlist",
    "local_playlist" to "Lokale Playlist",
)

private val SCENE_SLEEP_OPTIONS = listOf(
    null to "Aus",
    15 to "15 Min.",
    30 to "30 Min.",
    45 to "45 Min.",
    60 to "60 Min.",
    90 to "90 Min.",
)

private val SCENE_LED_OPTIONS = listOf(
    null to "Unverändert",
    true to "An",
    false to "Aus",
)

private data class SceneSourceEntry(
    val id: String,
    val title: String,
    val uri: String?,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceneEditorDialog(
    initialScene: SonosScene?,
    devices: List<DeviceInfo>,
    favorites: List<FavoriteItem>,
    radioStations: List<RadioStation>,
    sonosPlaylists: List<SonosPlaylist>,
    localPlaylists: List<SavedPlaylist>,
    onDismiss: () -> Unit,
    onSave: (SonosScene) -> Unit,
    onDelete: ((String) -> Unit)? = null,
) {
    var name by remember(initialScene) { mutableStateOf(initialScene?.name.orEmpty()) }
    var iconName by remember(initialScene) { mutableStateOf(initialScene?.iconName?.ifBlank { "music" } ?: "music") }
    var selectedDeviceIds by remember(initialScene) {
        mutableStateOf(initialScene?.targetDeviceIds?.toSet() ?: emptySet())
    }
    var groupTargets by remember(initialScene) { mutableStateOf(initialScene?.groupTargets ?: false) }

    var useDefaultVolume by remember(initialScene) { mutableStateOf(initialScene?.defaultVolume != null) }
    var defaultVolume by remember(initialScene) {
        mutableIntStateOf((initialScene?.defaultVolume ?: 25).coerceIn(0, 100))
    }

    var sourceKind by remember(initialScene) {
        mutableStateOf(initialScene?.sourceKind?.ifBlank { "keep" } ?: "keep")
    }
    var selectedSourceId by remember(initialScene) { mutableStateOf(initialScene?.sourceId) }
    var selectedSourceTitle by remember(initialScene) { mutableStateOf(initialScene?.sourceTitle) }
    var selectedSourceUri by remember(initialScene) { mutableStateOf(initialScene?.sourceUri) }
    var sourceDropdownExpanded by remember { mutableStateOf(false) }

    var sleepTimerMinutes by remember(initialScene) { mutableStateOf(initialScene?.sleepTimerMinutes) }
    var ledState by remember(initialScene) { mutableStateOf(initialScene?.ledState) }
    var confirmDeleteOpen by remember { mutableStateOf(false) }

    val sourceEntries: List<SceneSourceEntry> = remember(
        sourceKind,
        favorites,
        radioStations,
        sonosPlaylists,
        localPlaylists,
    ) {
        when (sourceKind) {
            "favorite" -> favorites.map { SceneSourceEntry(it.id, it.title, it.uri) }
            "radio" -> radioStations.map { SceneSourceEntry(it.id, it.name, it.streamUrl) }
            "sonos_playlist" -> sonosPlaylists.map { SceneSourceEntry(it.id, it.title, it.uri) }
            "local_playlist" -> localPlaylists.map { SceneSourceEntry(it.id, it.title, null) }
            else -> emptyList()
        }
    }

    val matchedSourceEntry = sourceEntries.firstOrNull { entry ->
        (!selectedSourceId.isNullOrBlank() && entry.id == selectedSourceId) ||
            (!selectedSourceUri.isNullOrBlank() && entry.uri == selectedSourceUri) ||
            (!selectedSourceTitle.isNullOrBlank() && entry.title == selectedSourceTitle)
    }

    val needsSourceSelection = sourceKind in setOf("favorite", "radio", "sonos_playlist", "local_playlist")
    val hasValidSource = !needsSourceSelection ||
        matchedSourceEntry != null ||
        !selectedSourceId.isNullOrBlank() ||
        !selectedSourceUri.isNullOrBlank()
    val canSave = name.trim().isNotEmpty() && hasValidSource

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialScene == null) "Neue Szene" else "Szene bearbeiten",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Name
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name *") },
                    placeholder = { Text("z. B. Guten Morgen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Icon selection
                Text(
                    text = "Symbol",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SCENE_ICON_OPTIONS.forEach { (key, label) ->
                        FilterChip(
                            selected = iconName == key,
                            onClick = { iconName = key },
                            label = { Text(label) },
                            leadingIcon = {
                                Icon(
                                    imageVector = sceneIconForName(key),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }

                HorizontalDivider()

                // Target rooms
                Text(
                    text = "Zielräume",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (devices.isEmpty()) {
                    Text(
                        text = "Keine Lautsprecher eingerichtet – es wird der aktive Raum verwendet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        devices.forEach { device ->
                            val checked = device.id in selectedDeviceIds
                            val roomLabel = device.name.ifBlank { device.ipAddress } +
                                if (!device.online) " (Offline)" else ""
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedDeviceIds = if (checked) {
                                            selectedDeviceIds - device.id
                                        } else {
                                            selectedDeviceIds + device.id
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        selectedDeviceIds = if (isChecked) {
                                            selectedDeviceIds + device.id
                                        } else {
                                            selectedDeviceIds - device.id
                                        }
                                    },
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = roomLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (selectedDeviceIds.isEmpty()) {
                        Text(
                            text = "Kein Raum gewählt – es wird der aktive Raum verwendet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selectedDeviceIds.size >= 2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Zielräume gruppieren",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = groupTargets,
                                onCheckedChange = { groupTargets = it },
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Default volume
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { useDefaultVolume = !useDefaultVolume },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = useDefaultVolume,
                        onCheckedChange = { useDefaultVolume = it },
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (useDefaultVolume) {
                            "Standard-Lautstärke: $defaultVolume %"
                        } else {
                            "Standard-Lautstärke setzen"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (useDefaultVolume) {
                    Slider(
                        value = defaultVolume.toFloat(),
                        onValueChange = { defaultVolume = it.roundToInt().coerceIn(0, 100) },
                        valueRange = 0f..100f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                HorizontalDivider()

                // Source selection
                Text(
                    text = "Wiedergabequelle",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SCENE_SOURCE_OPTIONS.forEach { (key, label) ->
                        FilterChip(
                            selected = sourceKind == key,
                            onClick = {
                                if (sourceKind != key) {
                                    sourceKind = key
                                    val firstEntry = when (key) {
                                        "favorite" -> favorites.firstOrNull()?.let { SceneSourceEntry(it.id, it.title, it.uri) }
                                        "radio" -> radioStations.firstOrNull()?.let { SceneSourceEntry(it.id, it.name, it.streamUrl) }
                                        "sonos_playlist" -> sonosPlaylists.firstOrNull()?.let { SceneSourceEntry(it.id, it.title, it.uri) }
                                        "local_playlist" -> localPlaylists.firstOrNull()?.let { SceneSourceEntry(it.id, it.title, null) }
                                        else -> null
                                    }
                                    selectedSourceId = firstEntry?.id
                                    selectedSourceTitle = firstEntry?.title
                                    selectedSourceUri = firstEntry?.uri
                                }
                            },
                            label = { Text(label) },
                        )
                    }
                }

                if (needsSourceSelection) {
                    if (sourceEntries.isEmpty()) {
                        val emptyHint = when (sourceKind) {
                            "favorite" -> "Keine Favoriten vorhanden."
                            "radio" -> "Keine Radiosender vorhanden."
                            "sonos_playlist" -> "Keine Sonos-Playlists vorhanden."
                            "local_playlist" -> "Keine lokalen Playlists vorhanden."
                            else -> "Keine Einträge vorhanden."
                        }
                        Text(
                            text = emptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val displayLabel = matchedSourceEntry?.title
                            ?: selectedSourceTitle?.takeIf { it.isNotBlank() }
                            ?: "Bitte auswählen …"
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { sourceDropdownExpanded = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = displayLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Quelle wählen",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = sourceDropdownExpanded,
                                onDismissRequest = { sourceDropdownExpanded = false },
                            ) {
                                sourceEntries.forEach { entry ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = entry.title,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        onClick = {
                                            selectedSourceId = entry.id
                                            selectedSourceTitle = entry.title
                                            selectedSourceUri = entry.uri
                                            sourceDropdownExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Sleep timer
                Text(
                    text = "Sleep-Timer",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SCENE_SLEEP_OPTIONS.forEach { (minutes, label) ->
                        FilterChip(
                            selected = sleepTimerMinutes == minutes,
                            onClick = { sleepTimerMinutes = minutes },
                            label = { Text(label) },
                        )
                    }
                }

                // LED state
                Text(
                    text = "Status-LED",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SCENE_LED_OPTIONS.forEach { (led, label) ->
                        FilterChip(
                            selected = ledState == led,
                            onClick = { ledState = led },
                            label = { Text(label) },
                        )
                    }
                }

                // Delete button when editing
                if (initialScene != null && onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider()
                    TextButton(
                        onClick = { confirmDeleteOpen = true },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Szene löschen")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val orderedTargetIds = if (devices.isNotEmpty()) {
                        devices.map { it.id }.filter { it in selectedDeviceIds }
                    } else {
                        selectedDeviceIds.toList()
                    }
                    val scene = SonosScene(
                        id = initialScene?.id?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                        name = name.trim(),
                        iconName = iconName,
                        targetDeviceIds = orderedTargetIds,
                        groupTargets = orderedTargetIds.size >= 2 && groupTargets,
                        volumeByDeviceId = initialScene?.volumeByDeviceId ?: emptyMap(),
                        defaultVolume = if (useDefaultVolume) defaultVolume else null,
                        sourceKind = sourceKind,
                        sourceId = if (needsSourceSelection) (matchedSourceEntry?.id ?: selectedSourceId) else null,
                        sourceTitle = if (needsSourceSelection) (matchedSourceEntry?.title ?: selectedSourceTitle) else null,
                        sourceUri = if (needsSourceSelection) (matchedSourceEntry?.uri ?: selectedSourceUri) else null,
                        sleepTimerMinutes = sleepTimerMinutes,
                        ledState = ledState,
                    )
                    onSave(scene)
                },
                enabled = canSave,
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

    if (confirmDeleteOpen && initialScene != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteOpen = false },
            title = { Text("Szene löschen?") },
            text = {
                Text("Möchtest du die Szene „${initialScene.name}“ wirklich entfernen?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteOpen = false
                        onDelete(initialScene.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteOpen = false }) {
                    Text("Abbrechen")
                }
            },
        )
    }
}
