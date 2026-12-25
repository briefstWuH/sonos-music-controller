package de.sonosmusiccontroller.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GroupWork
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Input
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.AudioInputInfo
import de.sonosmusiccontroller.app.data.model.DeviceHardwareSettings
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.security.ThemeMode
import de.sonosmusiccontroller.app.ui.components.AmazonStatusCard
import de.sonosmusiccontroller.app.ui.components.ClickableBadge
import de.sonosmusiccontroller.app.ui.components.SectionHeader
import de.sonosmusiccontroller.app.ui.components.SoundSettingsControls
import de.sonosmusiccontroller.app.ui.components.VolumeControlRow
import de.sonosmusiccontroller.app.ui.state.MainUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesSettingsScreen(
    state: MainUiState,
    onSelectDevice: (String) -> Unit,
    onSetVolume: (Int, String) -> Unit,
    onToggleMute: (String) -> Unit,
    onDiscover: () -> Unit,
    onAddSpeaker: (ip: String, customName: String?, onDone: (Boolean) -> Unit) -> Unit,
    onUpdateSpeaker: (oldIp: String, newIp: String, customName: String?, onDone: (Boolean) -> Unit) -> Unit,
    onRemoveSpeaker: (String) -> Unit,
    onCreateGroup: (coordinatorId: String, memberIds: List<String>) -> Unit,
    onRemoveGroupMember: (coordinatorId: String, deviceId: String) -> Unit,
    onSetGroupVolume: (coordinatorId: String, volume: Int) -> Unit,
    onSetGroupMute: (coordinatorId: String, mute: Boolean) -> Unit,
    onUpdateSound: (bass: Int?, treble: Int?, loudness: Boolean?, balance: Int?) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onBeginAmazonAuth: () -> Unit,
    onCompleteAmazonAuth: () -> Unit,
    onLogoutAmazonAuth: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onPauseAll: (() -> Unit)? = null,
    onStartPartyMode: (() -> Unit)? = null,
    onUngroupAll: (() -> Unit)? = null,
    onOpenAlarms: (() -> Unit)? = null,
    onSetLedState: ((Boolean) -> Unit)? = null,
    onSetButtonLockState: ((Boolean) -> Unit)? = null,
    onSetVolumeLimit: ((String, Int?) -> Unit)? = null,
    onPlayAudioInput: ((AudioInputInfo) -> Unit)? = null,
    onRequestAutoPauseOnCall: ((Boolean) -> Unit)? = null,
    onSetResumeAfterCall: ((Boolean) -> Unit)? = null,
    onOpenNfcWrite: (() -> Unit)? = null,
    onRequestExportBackup: (() -> Unit)? = null,
    onRequestImportBackup: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var showAddSpeakerDialog by remember { mutableStateOf(false) }
    var editingSpeaker by remember { mutableStateOf<DeviceInfo?>(null) }
    var showGroupDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                text = "Räume & Einstellungen",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        // Prominent Sonos speaker configuration card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Sonos-Boxen konfigurieren",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { showAddSpeakerDialog = true },
                            enabled = !state.isSavingSpeaker,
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
                            if (state.isDiscovering) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isDiscovering) "Sucht …" else "Im WLAN suchen")
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(18.dp)
                                .padding(top = 2.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Direkte Steuerung ohne Server: Es genügt, eine einzelne Sonos-Box per IPv4-Adresse einzutragen – alle weiteren Boxen und Gruppen im selben Haushalt werden automatisch erkannt.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Speaker list
        item {
            SectionHeader(title = "Lautsprecher (${state.devices.size})")
        }
        if (state.devices.isEmpty()) {
            item {
                Text(
                    text = "Noch keine Sonos-Lautsprecher eingetragen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.devices, key = { it.id }) { device ->
                SpeakerCard(
                    device = device,
                    isSelected = device.id == state.selectedDeviceId,
                    onSelect = { onSelectDevice(device.id) },
                    onVolumeChange = { vol -> onSetVolume(vol, device.id) },
                    onToggleMute = { onToggleMute(device.id) },
                    onEdit = { editingSpeaker = device },
                    onRemove = { onRemoveSpeaker(device.ipAddress.ifBlank { device.id }) },
                )
            }
        }

        // Groups
        item {
            SectionHeader(
                title = "Gruppenverwaltung",
                actionLabel = if (state.devices.size >= 2) "Gruppe bilden" else null,
                onAction = if (state.devices.size >= 2) ({ showGroupDialog = true }) else null,
            )
        }
        if (state.devices.isNotEmpty()) {
            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onPauseAll?.invoke() },
                        enabled = !state.householdActionBusy && onPauseAll != null,
                    ) {
                        Icon(
                            Icons.Rounded.PauseCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Alle pausieren")
                    }
                    if (state.devices.size >= 2) {
                        FilledTonalButton(
                            onClick = { onStartPartyMode?.invoke() },
                            enabled = !state.householdActionBusy && onStartPartyMode != null,
                        ) {
                            Icon(
                                Icons.Rounded.SpeakerGroup,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Überall abspielen")
                        }
                    }
                    if (state.groups.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { onUngroupAll?.invoke() },
                            enabled = !state.householdActionBusy && onUngroupAll != null,
                        ) {
                            Icon(
                                Icons.Rounded.LinkOff,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Alle trennen")
                        }
                    }
                }
            }
        }
        if (state.groups.isEmpty()) {
            item {
                Text(
                    text = "Derzeit keine aktiven Lautsprechergruppen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.groups, key = { it.id }) { group ->
                GroupCard(
                    group = group,
                    onVolumeChange = { vol -> onSetGroupVolume(group.coordinatorId, vol) },
                    onToggleMute = { onSetGroupMute(group.coordinatorId, !group.mute) },
                    onRemoveMember = { memberId -> onRemoveGroupMember(group.coordinatorId, memberId) },
                )
            }
        }

        // Sonos-Wecker
        item {
            SectionHeader(title = "Sonos-Wecker")
        }
        item {
            val activeAlarmCount = state.alarms.count { it.enabled }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Wecker auf der Sonos-Box",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (state.alarms.isNotEmpty()) {
                                "$activeAlarmCount von ${state.alarms.size} Weckern aktiv"
                            } else {
                                "Wecker direkt auf deinen Sonos-Boxen verwalten."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = { onOpenAlarms?.invoke() },
                        enabled = onOpenAlarms != null,
                    ) {
                        Text("Wecker verwalten")
                    }
                }
            }
        }

        // Sound EQ
        item {
            SectionHeader(
                title = "Klangsteuerung (${state.activeDevice?.name ?: "Aktiv"})",
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                SoundSettingsControls(
                    sound = state.soundSettings,
                    onUpdateSound = onUpdateSound,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        // Geräte-Einstellungen (für aktiven Raum)
        state.activeDevice?.let { activeDevice ->
            item {
                SectionHeader(title = "Geräte-Einstellungen (${activeDevice.name})")
            }
            item {
                DeviceHardwareAndLimitCard(
                    activeDevice = activeDevice,
                    hardwareSettings = state.hardwareSettings,
                    currentLimit = state.volumeLimits[activeDevice.id],
                    onSetLedState = onSetLedState,
                    onSetButtonLockState = onSetButtonLockState,
                    onSetVolumeLimit = onSetVolumeLimit,
                )
            }
        }

        // Eingangsquellen (Line-In)
        if (state.audioInputs.isNotEmpty()) {
            item {
                SectionHeader(title = "Eingangsquellen (Line-In)")
            }
            items(state.audioInputs, key = { "${it.deviceId}_${it.streamUri}" }) { input ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Input,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = input.inputName.ifBlank { "Line-In" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = input.roomName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { onPlayAudioInput?.invoke(input) },
                            enabled = onPlayAudioInput != null,
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Abspielen")
                        }
                    }
                }
            }
        }

        // Amazon Account
        item {
            SectionHeader(title = "Amazon Music-Konto")
        }
        item {
            AmazonStatusCard(
                status = state.amazonAuth,
                busy = state.amazonAuthBusy,
                onBeginAuth = onBeginAmazonAuth,
                onCompleteAuth = onCompleteAmazonAuth,
                onLogout = onLogoutAmazonAuth,
                onOpenPendingUrl = onOpenUrl,
            )
        }
        item {
            Text(
                text = "Amazon-Music-Zugangsdaten werden direkt auf diesem Gerät verschlüsselt im Android Keystore gespeichert.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // Theme & Dynamic Color
        item {
            SectionHeader(title = "Darstellung")
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Farbschema", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ThemeMode.SYSTEM to "System",
                            ThemeMode.DARK to "Dunkel",
                            ThemeMode.LIGHT to "Hell",
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = state.preferences.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamische Farben (Material You)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Farben automatisch vom System-Hintergrund übernehmen (ab Android 12)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.preferences.dynamicColor,
                            onCheckedChange = onSetDynamicColor,
                        )
                    }
                }
            }
        }

        // Android-Extras & Datensicherung
        item {
            SectionHeader(title = "Android-Extras & Datensicherung")
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bei Anruf pausieren", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Pausiert laufende Sonos-Boxen automatisch bei eingehenden oder aktiven Anrufen",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.preferences.autoPauseOnCall,
                            enabled = onRequestAutoPauseOnCall != null,
                            onCheckedChange = { checked -> onRequestAutoPauseOnCall?.invoke(checked) },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Nach Anruf fortsetzen", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Setzt zuvor pausierte Lautsprecher nach Gesprächsende automatisch fort",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.preferences.resumeAfterCall,
                            enabled = state.preferences.autoPauseOnCall && onSetResumeAfterCall != null,
                            onCheckedChange = { checked -> onSetResumeAfterCall?.invoke(checked) },
                        )
                    }

                    HorizontalDivider()

                    OutlinedButton(
                        onClick = { onOpenNfcWrite?.invoke() },
                        enabled = onOpenNfcWrite != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Nfc,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("NFC-Tag beschreiben")
                    }

                    HorizontalDivider()

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onRequestExportBackup?.invoke() },
                            enabled = !state.backupBusy && onRequestExportBackup != null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Backup exportieren (JSON)")
                        }
                        OutlinedButton(
                            onClick = { onRequestImportBackup?.invoke() },
                            enabled = !state.backupBusy && onRequestImportBackup != null,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Upload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Backup importieren (JSON)")
                        }
                    }

                    Row(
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
                            text = "Amazon-Music-Anmeldedaten werden aus Sicherheitsgründen niemals im Backup exportiert.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showAddSpeakerDialog) {
        SpeakerConfigDialog(
            heading = "Sonos-Box per IP hinzufügen",
            initialIp = "",
            initialName = "",
            busy = state.isSavingSpeaker,
            onDismiss = { showAddSpeakerDialog = false },
            onSave = { ip, name ->
                onAddSpeaker(ip, name) { success ->
                    if (success) showAddSpeakerDialog = false
                }
            },
        )
    }

    editingSpeaker?.let { speaker ->
        SpeakerConfigDialog(
            heading = "Sonos-Box bearbeiten",
            initialIp = speaker.ipAddress,
            initialName = speaker.customName.orEmpty(),
            busy = state.isSavingSpeaker,
            onDismiss = { editingSpeaker = null },
            onSave = { ip, name ->
                onUpdateSpeaker(speaker.ipAddress, ip, name) { success ->
                    if (success) editingSpeaker = null
                }
            },
        )
    }

    if (showGroupDialog) {
        CreateGroupDialog(
            devices = state.devices,
            defaultCoordinatorId = state.selectedDeviceId.ifBlank { state.devices.firstOrNull()?.id.orEmpty() },
            onDismiss = { showGroupDialog = false },
            onConfirm = { coordinatorId, members ->
                showGroupDialog = false
                onCreateGroup(coordinatorId, members)
            },
        )
    }
}

@Composable
private fun SpeakerCard(
    device: DeviceInfo,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        onClick = onSelect,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Speaker,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (isSelected) ClickableBadge(text = "Aktiv")
                        ClickableBadge(text = if (device.online) "Online" else "Offline")
                    }
                    Text(
                        text = listOfNotNull(
                            device.modelName.ifBlank { null },
                            device.ipAddress.ifBlank { null },
                            device.displayVersion.ifBlank { device.firmwareVersion.ifBlank { null } }?.let { "FW $it" },
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Bearbeiten")
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Entfernen")
                }
            }
            Spacer(Modifier.height(6.dp))
            VolumeControlRow(
                volume = device.volume,
                muted = device.mute,
                onVolumeChange = onVolumeChange,
                onToggleMute = onToggleMute,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupCard(
    group: SpeakerGroup,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onRemoveMember: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GroupWork, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = group.coordinatorName.ifBlank { "Gruppe" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                group.memberIds.forEachIndexed { idx, memberId ->
                    val label = group.memberNames.getOrNull(idx) ?: memberId
                    FilterChip(
                        selected = true,
                        onClick = { if (memberId != group.coordinatorId) onRemoveMember(memberId) },
                        label = { Text(label) },
                        trailingIcon = if (memberId != group.coordinatorId) {
                            { Icon(Icons.Rounded.Close, contentDescription = "Entfernen", modifier = Modifier.size(16.dp)) }
                        } else {
                            null
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            VolumeControlRow(
                volume = group.volume,
                muted = group.mute,
                onVolumeChange = onVolumeChange,
                onToggleMute = onToggleMute,
                label = "Gruppenlautstärke",
            )
        }
    }
}

@Composable
private fun SpeakerConfigDialog(
    heading: String,
    initialIp: String,
    initialName: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (ip: String, customName: String?) -> Unit,
) {
    var ip by remember { mutableStateOf(initialIp) }
    var name by remember { mutableStateOf(initialName) }
    val normalized = UrlUtils.normalizeIpAddress(ip)
    val ipValid = normalized.isEmpty() || UrlUtils.isValidIpv4(normalized)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("IPv4-Adresse") },
                    placeholder = { Text("192.168.1.50") },
                    isError = !ipValid,
                    supportingText = if (!ipValid) {
                        { Text("Bitte gültige IPv4-Adresse eingeben") }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Raumname / Anzeigename (optional)") },
                    placeholder = { Text("Wohnzimmer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Beim Speichern wird die Verbindung zur Box direkt getestet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(normalized, name.trim().ifBlank { null }) },
                enabled = UrlUtils.isValidIpv4(normalized) && !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (busy) "Prüft …" else "Speichern & testen")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Abbrechen")
            }
        },
    )
}

@Composable
private fun CreateGroupDialog(
    devices: List<DeviceInfo>,
    defaultCoordinatorId: String,
    onDismiss: () -> Unit,
    onConfirm: (coordinatorId: String, memberIds: List<String>) -> Unit,
) {
    var coordinatorId by remember { mutableStateOf(defaultCoordinatorId) }
    val selectedMembers = remember {
        mutableStateListOf<String>().apply {
            devices.map { it.id }.filter { it != coordinatorId }.forEach { add(it) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gruppe zusammenstellen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Wähle den Hauptlautsprecher und die weiteren Räume:", style = MaterialTheme.typography.bodyMedium)
                devices.forEach { device ->
                    val isCoord = device.id == coordinatorId
                    val isChecked = isCoord || device.id in selectedMembers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isChecked,
                            enabled = !isCoord,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (device.id !in selectedMembers) selectedMembers.add(device.id)
                                } else {
                                    selectedMembers.remove(device.id)
                                }
                            },
                        )
                        Text(
                            text = if (isCoord) "${device.name} (Hauptraum)" else device.name,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                coordinatorId = device.id
                                selectedMembers.remove(device.id)
                            },
                            enabled = !isCoord,
                        ) {
                            Text("Hauptraum")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(coordinatorId, selectedMembers.toList()) },
                enabled = coordinatorId.isNotBlank() && selectedMembers.isNotEmpty(),
            ) {
                Text("Gruppe speichern")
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
private fun DeviceHardwareAndLimitCard(
    activeDevice: DeviceInfo,
    hardwareSettings: DeviceHardwareSettings?,
    currentLimit: Int?,
    onSetLedState: ((Boolean) -> Unit)?,
    onSetButtonLockState: ((Boolean) -> Unit)?,
    onSetVolumeLimit: ((String, Int?) -> Unit)?,
) {
    val supportsLed = hardwareSettings?.supportsLed == true
    val supportsButtonLock = hardwareSettings?.supportsButtonLock == true
    var sliderLimit by remember(activeDevice.id, currentLimit) {
        mutableIntStateOf((currentLimit ?: 70).coerceIn(10, 100))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (supportsLed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Status-LED", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Weiße Statusleuchte am Lautsprecher ein- oder ausschalten",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = hardwareSettings?.ledOn == true,
                        enabled = onSetLedState != null,
                        onCheckedChange = { checked -> onSetLedState?.invoke(checked) },
                    )
                }
            }

            if (supportsButtonLock) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Touch-Tastensperre", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Sperrt die Tasten direkt am Lautsprecher gegen versehentliche Bedienung",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = hardwareSettings?.buttonLockOn == true,
                        enabled = onSetButtonLockState != null,
                        onCheckedChange = { checked -> onSetButtonLockState?.invoke(checked) },
                    )
                }
            }

            if (supportsLed || supportsButtonLock) {
                HorizontalDivider()
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lautstärke-Limit", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (currentLimit != null) "Max. $sliderLimit%" else "Kein Limit",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (currentLimit != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Limit aktivieren",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Switch(
                        checked = currentLimit != null,
                        enabled = onSetVolumeLimit != null,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                onSetVolumeLimit?.invoke(activeDevice.id, sliderLimit)
                            } else {
                                onSetVolumeLimit?.invoke(activeDevice.id, null)
                            }
                        },
                    )
                }
            }

            if (currentLimit != null) {
                Slider(
                    value = sliderLimit.toFloat(),
                    onValueChange = { value ->
                        sliderLimit = value.roundToInt().coerceIn(10, 100)
                    },
                    onValueChangeFinished = {
                        onSetVolumeLimit?.invoke(activeDevice.id, sliderLimit)
                    },
                    valueRange = 10f..100f,
                    enabled = onSetVolumeLimit != null,
                )
            }
        }
    }
}
