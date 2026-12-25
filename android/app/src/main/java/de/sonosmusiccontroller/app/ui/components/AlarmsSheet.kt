package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.SonosAlarm
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.ui.format.Formatters
import java.util.Locale
import kotlin.math.roundToInt

private const val SONOS_BUZZER_URI = "x-rincon-buzzer:0"

private enum class AlarmSourceKind(val label: String) {
    BUZZER("Klingelton"),
    FAVORITE("Favorit"),
    RADIO("Radio"),
    PLAYLIST("Playlist"),
}

private enum class RecurrencePreset(val label: String) {
    ONCE("Einmalig"),
    DAILY("Täglich"),
    WEEKDAYS("Werktags"),
    WEEKENDS("Wochenende"),
    CUSTOM("Benutzerdefiniert"),
}

private val WEEKDAY_OPTIONS: List<Pair<Char, String>> = listOf(
    '1' to "Mo",
    '2' to "Di",
    '3' to "Mi",
    '4' to "Do",
    '5' to "Fr",
    '6' to "Sa",
    '0' to "So",
)

private val DURATION_OPTIONS: List<Pair<String, String>> = listOf(
    "00:30:00" to "30 Min.",
    "01:00:00" to "1 Std.",
    "02:00:00" to "2 Std.",
    "" to "Unbegrenzt",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlarmsSheet(
    alarms: List<SonosAlarm>,
    loading: Boolean,
    devices: List<DeviceInfo>,
    favorites: List<FavoriteItem>,
    radioStations: List<RadioStation>,
    sonosPlaylists: List<SonosPlaylist>,
    onRefresh: () -> Unit,
    onCreateAlarm: (SonosAlarm) -> Unit,
    onUpdateAlarm: (SonosAlarm) -> Unit,
    onToggleEnabled: (SonosAlarm) -> Unit,
    onDeleteAlarm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingAlarm by remember { mutableStateOf<SonosAlarm?>(null) }
    var deletingAlarm by remember { mutableStateOf<SonosAlarm?>(null) }

    val deviceNamesById = remember(devices) {
        devices.associate { it.id to it.name }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Sonos-Wecker",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onRefresh, enabled = !loading) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Wecker aktualisieren",
                        )
                    }
                    FilledTonalButton(
                        onClick = { showCreateDialog = true },
                        enabled = devices.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Neu")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(18.dp)
                        .padding(top = 2.dp),
                )
                Text(
                    text = "Wecker laufen direkt auf der Sonos-Box – auch wenn dein Smartphone ausgeschaltet ist.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            when {
                loading && alarms.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Wecker werden geladen …",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                alarms.isEmpty() -> {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Noch keine Wecker eingerichtet",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Tippe auf „Neu“, um einen Wecker direkt auf einer Sonos-Box anzulegen.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(alarms, key = { it.id.ifBlank { "${it.roomUuid}_${it.startLocalTime}" } }) { alarm ->
                            val roomName = deviceNamesById[alarm.roomUuid]
                                ?: alarm.roomUuid.ifBlank { "Unbekannter Raum" }
                            val sourceSummary = resolveAlarmSourceSummary(
                                alarm = alarm,
                                favorites = favorites,
                                radioStations = radioStations,
                                sonosPlaylists = sonosPlaylists,
                            )
                            AlarmListCard(
                                alarm = alarm,
                                roomName = roomName,
                                sourceSummary = sourceSummary,
                                onToggleEnabled = { onToggleEnabled(alarm) },
                                onEdit = { editingAlarm = alarm },
                                onDelete = { deletingAlarm = alarm },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }

    if (showCreateDialog) {
        AlarmEditorDialog(
            initialAlarm = null,
            devices = devices,
            favorites = favorites,
            radioStations = radioStations,
            sonosPlaylists = sonosPlaylists,
            onDismiss = { showCreateDialog = false },
            onSave = { newAlarm ->
                showCreateDialog = false
                onCreateAlarm(newAlarm)
            },
        )
    }

    editingAlarm?.let { alarm ->
        AlarmEditorDialog(
            initialAlarm = alarm,
            devices = devices,
            favorites = favorites,
            radioStations = radioStations,
            sonosPlaylists = sonosPlaylists,
            onDismiss = { editingAlarm = null },
            onSave = { updated ->
                editingAlarm = null
                onUpdateAlarm(updated)
            },
        )
    }

    deletingAlarm?.let { alarm ->
        val roomName = deviceNamesById[alarm.roomUuid] ?: alarm.roomUuid.ifBlank { "Sonos-Box" }
        AlertDialog(
            onDismissRequest = { deletingAlarm = null },
            title = { Text("Wecker löschen?") },
            text = {
                Text(
                    "Möchtest du den Wecker um ${Formatters.formatAlarmTime(alarm.startLocalTime)} Uhr ($roomName) wirklich entfernen?",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = alarm.id
                        deletingAlarm = null
                        onDeleteAlarm(id)
                    },
                ) {
                    Text("Löschen")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingAlarm = null }) {
                    Text("Abbrechen")
                }
            },
        )
    }
}

@Composable
private fun AlarmListCard(
    alarm: SonosAlarm,
    roomName: String,
    sourceSummary: String,
    onToggleEnabled: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (alarm.enabled) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = Formatters.formatAlarmTime(alarm.startLocalTime),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = Formatters.formatAlarmRecurrence(alarm.recurrence),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "$roomName • ${alarm.volume}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sourceSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Edit, contentDescription = "Wecker bearbeiten")
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Wecker löschen")
            }
            Spacer(Modifier.width(4.dp))
            Switch(
                checked = alarm.enabled,
                onCheckedChange = { onToggleEnabled() },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmEditorDialog(
    initialAlarm: SonosAlarm?,
    devices: List<DeviceInfo>,
    favorites: List<FavoriteItem>,
    radioStations: List<RadioStation>,
    sonosPlaylists: List<SonosPlaylist>,
    onDismiss: () -> Unit,
    onSave: (SonosAlarm) -> Unit,
) {
    val (initHour, initMinute) = remember(initialAlarm) {
        parseAlarmTime(initialAlarm?.startLocalTime)
    }
    var hour by remember(initialAlarm) { mutableIntStateOf(initHour) }
    var minute by remember(initialAlarm) { mutableIntStateOf(initMinute) }

    val initRecurrencePreset = remember(initialAlarm) {
        when (initialAlarm?.recurrence?.uppercase(Locale.ROOT)) {
            "ONCE" -> RecurrencePreset.ONCE
            "DAILY", null, "" -> RecurrencePreset.DAILY
            "WEEKDAYS" -> RecurrencePreset.WEEKDAYS
            "WEEKENDS" -> RecurrencePreset.WEEKENDS
            else -> RecurrencePreset.CUSTOM
        }
    }
    var recurrencePreset by remember(initialAlarm) { mutableStateOf(initRecurrencePreset) }
    val customDays = remember(initialAlarm) {
        mutableStateListOf<Char>().apply {
            val raw = initialAlarm?.recurrence?.uppercase(Locale.ROOT).orEmpty()
            if (raw.startsWith("ON_")) {
                raw.removePrefix("ON_").asSequence().filter { it in '0'..'6' }.distinct().forEach { add(it) }
            }
            if (isEmpty()) {
                addAll(listOf('1', '2', '3', '4', '5'))
            }
        }
    }

    var roomUuid by remember(initialAlarm, devices) {
        mutableStateOf(
            initialAlarm?.roomUuid?.takeIf { it.isNotBlank() }
                ?: devices.firstOrNull()?.id.orEmpty(),
        )
    }
    var volume by remember(initialAlarm) {
        mutableIntStateOf((initialAlarm?.volume ?: 25).coerceIn(0, 100))
    }
    var duration by remember(initialAlarm) {
        mutableStateOf(initialAlarm?.duration ?: "01:00:00")
    }
    var includeLinkedZones by remember(initialAlarm) {
        mutableStateOf(initialAlarm?.includeLinkedZones ?: false)
    }
    var enabled by remember(initialAlarm) {
        mutableStateOf(initialAlarm?.enabled ?: true)
    }

    val playableFavorites = remember(favorites) {
        favorites.filter { !it.uri.isNullOrBlank() }
    }

    val initialSourceKind = remember(initialAlarm, playableFavorites, radioStations, sonosPlaylists) {
        val uri = initialAlarm?.programUri.orEmpty()
        when {
            uri.isBlank() || uri == SONOS_BUZZER_URI -> AlarmSourceKind.BUZZER
            playableFavorites.any { it.uri == uri } -> AlarmSourceKind.FAVORITE
            radioStations.any { formatRadioAlarmUri(it.streamUrl) == uri || it.streamUrl == uri } -> AlarmSourceKind.RADIO
            sonosPlaylists.any { it.uri == uri } -> AlarmSourceKind.PLAYLIST
            else -> AlarmSourceKind.BUZZER
        }
    }

    var sourceKind by remember(initialAlarm) { mutableStateOf(initialSourceKind) }
    var programUri by remember(initialAlarm) {
        mutableStateOf(initialAlarm?.programUri?.ifBlank { SONOS_BUZZER_URI } ?: SONOS_BUZZER_URI)
    }
    var programMetaData by remember(initialAlarm) {
        mutableStateOf(initialAlarm?.programMetaData.orEmpty())
    }

    val effectiveRecurrence = when (recurrencePreset) {
        RecurrencePreset.ONCE -> "ONCE"
        RecurrencePreset.DAILY -> "DAILY"
        RecurrencePreset.WEEKDAYS -> "WEEKDAYS"
        RecurrencePreset.WEEKENDS -> "WEEKENDS"
        RecurrencePreset.CUSTOM -> {
            val digits = customDays.distinct().sorted().joinToString("")
            if (digits.isNotEmpty()) "ON_$digits" else ""
        }
    }

    val canSave = roomUuid.isNotBlank() &&
        effectiveRecurrence.isNotBlank() &&
        programUri.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialAlarm == null) "Neuer Wecker" else "Wecker bearbeiten")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Uhrzeit
                Text("Uhrzeit", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimeStepper(
                        label = "Stunde",
                        valueText = String.format(Locale.ROOT, "%02d", hour),
                        onDecrement = { hour = (hour + 23) % 24 },
                        onIncrement = { hour = (hour + 1) % 24 },
                    )
                    Text(
                        text = ":",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TimeStepper(
                        label = "Minute",
                        valueText = String.format(Locale.ROOT, "%02d", minute),
                        onDecrement = { minute = (minute + 59) % 60 },
                        onIncrement = { minute = (minute + 1) % 60 },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0, 15, 30, 45).forEach { presetMinute ->
                        FilterChip(
                            selected = minute == presetMinute,
                            onClick = { minute = presetMinute },
                            label = { Text(String.format(Locale.ROOT, ":%02d", presetMinute)) },
                        )
                    }
                }

                HorizontalDivider()

                // Wiederholung
                Text("Wiederholung", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RecurrencePreset.entries.forEach { preset ->
                        FilterChip(
                            selected = recurrencePreset == preset,
                            onClick = { recurrencePreset = preset },
                            label = { Text(preset.label) },
                        )
                    }
                }
                if (recurrencePreset == RecurrencePreset.CUSTOM) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WEEKDAY_OPTIONS.forEach { (digit, label) ->
                            val selected = digit in customDays
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (selected) {
                                        customDays.remove(digit)
                                    } else {
                                        customDays.add(digit)
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    if (customDays.isEmpty()) {
                        Text(
                            text = "Bitte mindestens einen Wochentag auswählen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                HorizontalDivider()

                // Raum
                Text("Raum", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (devices.isEmpty()) {
                    Text(
                        text = "Keine Sonos-Lautsprecher verfügbar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        devices.forEach { device ->
                            FilterChip(
                                selected = roomUuid == device.id,
                                onClick = { roomUuid = device.id },
                                label = { Text(device.name) },
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Lautstärke
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Lautstärke", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("$volume%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = volume.toFloat(),
                    onValueChange = { volume = it.roundToInt().coerceIn(0, 100) },
                    valueRange = 0f..100f,
                )

                HorizontalDivider()

                // Dauer
                Text("Dauer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DURATION_OPTIONS.forEach { (value, label) ->
                        FilterChip(
                            selected = duration == value,
                            onClick = { duration = value },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider()

                // Quelle
                Text("Weckton / Quelle", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AlarmSourceKind.entries.forEach { kind ->
                        FilterChip(
                            selected = sourceKind == kind,
                            onClick = {
                                sourceKind = kind
                                when (kind) {
                                    AlarmSourceKind.BUZZER -> {
                                        programUri = SONOS_BUZZER_URI
                                        programMetaData = ""
                                    }
                                    AlarmSourceKind.FAVORITE -> {
                                        val first = playableFavorites.firstOrNull()
                                        programUri = first?.uri.orEmpty()
                                        programMetaData = first?.meta.orEmpty()
                                    }
                                    AlarmSourceKind.RADIO -> {
                                        val first = radioStations.firstOrNull()
                                        programUri = first?.let { formatRadioAlarmUri(it.streamUrl) }.orEmpty()
                                        programMetaData = ""
                                    }
                                    AlarmSourceKind.PLAYLIST -> {
                                        val first = sonosPlaylists.firstOrNull()
                                        programUri = first?.uri.orEmpty()
                                        programMetaData = ""
                                    }
                                }
                            },
                            label = { Text(kind.label) },
                        )
                    }
                }

                when (sourceKind) {
                    AlarmSourceKind.BUZZER -> {
                        Text(
                            text = "Verwendet den integrierten Sonos-Klingelton.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AlarmSourceKind.FAVORITE -> {
                        if (playableFavorites.isEmpty()) {
                            Text(
                                text = "Keine abspielbaren Sonos-Favoriten vorhanden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                playableFavorites.forEach { fav ->
                                    val favUri = fav.uri.orEmpty()
                                    AlarmSourceRadioRow(
                                        title = fav.title,
                                        subtitle = fav.subtitle,
                                        selected = programUri == favUri,
                                        onClick = {
                                            programUri = favUri
                                            programMetaData = fav.meta.orEmpty()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    AlarmSourceKind.RADIO -> {
                        if (radioStations.isEmpty()) {
                            Text(
                                text = "Keine gespeicherten Radiosender vorhanden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                radioStations.forEach { station ->
                                    val stationUri = formatRadioAlarmUri(station.streamUrl)
                                    AlarmSourceRadioRow(
                                        title = station.name,
                                        subtitle = station.genre,
                                        selected = programUri == stationUri || programUri == station.streamUrl,
                                        onClick = {
                                            programUri = stationUri
                                            programMetaData = ""
                                        },
                                    )
                                }
                            }
                        }
                    }

                    AlarmSourceKind.PLAYLIST -> {
                        if (sonosPlaylists.isEmpty()) {
                            Text(
                                text = "Keine Sonos-Playlists vorhanden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                sonosPlaylists.forEach { playlist ->
                                    AlarmSourceRadioRow(
                                        title = playlist.title,
                                        subtitle = playlist.trackCount?.let { "$it Titel" },
                                        selected = programUri == playlist.uri,
                                        onClick = {
                                            programUri = playlist.uri
                                            programMetaData = ""
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Schalter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Verknüpfte Räume einbeziehen",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = includeLinkedZones,
                        onCheckedChange = { includeLinkedZones = it },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Aktiviert",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val timeString = String.format(Locale.ROOT, "%02d:%02d:00", hour, minute)
                    val result = (initialAlarm ?: SonosAlarm()).copy(
                        startLocalTime = timeString,
                        duration = duration,
                        recurrence = effectiveRecurrence,
                        enabled = enabled,
                        roomUuid = roomUuid,
                        programUri = programUri,
                        programMetaData = programMetaData,
                        volume = volume,
                        includeLinkedZones = includeLinkedZones,
                    )
                    onSave(result)
                },
                enabled = canSave,
            ) {
                Text(if (initialAlarm == null) "Erstellen" else "Speichern")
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
private fun TimeStepper(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onDecrement,
                modifier = Modifier.size(40.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "$label verringern", modifier = Modifier.size(18.dp))
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            OutlinedButton(
                onClick = onIncrement,
                modifier = Modifier.size(40.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "$label erhöhen", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun AlarmSourceRadioRow(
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

private fun parseAlarmTime(hhMmSs: String?): Pair<Int, Int> {
    val parts = hhMmSs?.trim()?.split(":").orEmpty()
    val hour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 7
    val minute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    return hour to minute
}

private fun formatRadioAlarmUri(streamUrl: String): String {
    val trimmed = streamUrl.trim()
    return when {
        trimmed.startsWith("http://", ignoreCase = true) ->
            "x-rincon-mp3radio://${trimmed.removePrefix("http://").removePrefix("HTTP://")}"
        trimmed.startsWith("https://", ignoreCase = true) ->
            "x-rincon-mp3radio://${trimmed.removePrefix("https://").removePrefix("HTTPS://")}"
        else -> trimmed
    }
}

private fun resolveAlarmSourceSummary(
    alarm: SonosAlarm,
    favorites: List<FavoriteItem>,
    radioStations: List<RadioStation>,
    sonosPlaylists: List<SonosPlaylist>,
): String {
    val uri = alarm.programUri.trim()
    if (uri.isEmpty() || uri == SONOS_BUZZER_URI) {
        return "Sonos-Klingelton"
    }
    favorites.firstOrNull { it.uri == uri }?.let { return "Favorit: ${it.title}" }
    radioStations.firstOrNull {
        formatRadioAlarmUri(it.streamUrl) == uri || it.streamUrl == uri
    }?.let { return "Radio: ${it.name}" }
    sonosPlaylists.firstOrNull { it.uri == uri }?.let { return "Playlist: ${it.title}" }
    return "Eigene Audioquelle"
}
