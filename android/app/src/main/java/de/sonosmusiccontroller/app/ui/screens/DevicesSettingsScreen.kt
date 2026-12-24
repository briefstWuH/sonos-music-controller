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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GroupWork
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.data.security.ThemeMode
import de.sonosmusiccontroller.app.ui.components.AmazonStatusCard
import de.sonosmusiccontroller.app.ui.components.ClickableBadge
import de.sonosmusiccontroller.app.ui.components.SectionHeader
import de.sonosmusiccontroller.app.ui.components.SoundSettingsControls
import de.sonosmusiccontroller.app.ui.components.VolumeControlRow
import de.sonosmusiccontroller.app.ui.state.MainUiState

@Composable
fun DevicesSettingsScreen(
    state: MainUiState,
    onSelectDevice: (String) -> Unit,
    onSetVolume: (Int, String) -> Unit,
    onToggleMute: (String) -> Unit,
    onDiscover: () -> Unit,
    onAddManualDevice: (ip: String, room: String?) -> Unit,
    onRemoveManualDevice: (String) -> Unit,
    onCreateGroup: (coordinatorId: String, memberIds: List<String>) -> Unit,
    onRemoveGroupMember: (coordinatorId: String, deviceId: String) -> Unit,
    onSetGroupVolume: (coordinatorId: String, volume: Int) -> Unit,
    onSetGroupMute: (coordinatorId: String, mute: Boolean) -> Unit,
    onUpdateSound: (bass: Int?, treble: Int?, loudness: Boolean?, balance: Int?) -> Unit,
    onSaveConnection: (url: String, token: String) -> Unit,
    onTestConnection: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onBeginAmazonAuth: () -> Unit,
    onCompleteAmazonAuth: () -> Unit,
    onLogoutAmazonAuth: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showManualDialog by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }

    var backendUrlInput by remember(state.preferences.backendUrl) { mutableStateOf(state.preferences.backendUrl) }
    var apiTokenInput by remember(state.preferences.apiToken) { mutableStateOf(state.preferences.apiToken) }
    var tokenVisible by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text(
                text = "Lautsprecher & Einstellungen",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
        }

        // Discovery & manual IP
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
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
                    Text("Suche (SSDP)")
                }
                OutlinedButton(
                    onClick = { showManualDialog = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("IP manuell")
                }
            }
        }

        // Speaker list
        item {
            SectionHeader(title = "Lautsprecher (${state.devices.size})")
        }
        items(state.devices, key = { it.id }) { device ->
            SpeakerCard(
                device = device,
                isSelected = device.id == state.selectedDeviceId,
                onSelect = { onSelectDevice(device.id) },
                onVolumeChange = { vol -> onSetVolume(vol, device.id) },
                onToggleMute = { onToggleMute(device.id) },
                onRemoveManual = if (device.id.startsWith("manual_", ignoreCase = true)) {
                    { onRemoveManualDevice(device.id) }
                } else {
                    null
                },
            )
        }

        // Groups
        item {
            SectionHeader(
                title = "Gruppenverwaltung",
                actionLabel = if (state.devices.size >= 2) "Gruppe bilden" else null,
                onAction = if (state.devices.size >= 2) ({ showGroupDialog = true }) else null,
            )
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

        // Backend connection settings
        item {
            SectionHeader(title = "Backend-Verbindung")
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = backendUrlInput,
                        onValueChange = { backendUrlInput = it },
                        label = { Text("Server-Adresse") },
                        placeholder = { Text(SecureCredentialStore.DEFAULT_TAILSCALE_URL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = backendUrlInput == SecureCredentialStore.DEFAULT_TAILSCALE_URL,
                            onClick = { backendUrlInput = SecureCredentialStore.DEFAULT_TAILSCALE_URL },
                            label = { Text("Tailscale HTTPS") },
                        )
                        FilterChip(
                            selected = backendUrlInput == SecureCredentialStore.DEFAULT_LAN_URL,
                            onClick = { backendUrlInput = SecureCredentialStore.DEFAULT_LAN_URL },
                            label = { Text("Heimnetz LAN") },
                        )
                    }
                    OutlinedTextField(
                        value = apiTokenInput,
                        onValueChange = { apiTokenInput = it },
                        label = { Text("API-Token") },
                        singleLine = true,
                        visualTransformation = if (tokenVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    imageVector = if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Token ein-/ausblenden",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onSaveConnection(backendUrlInput, apiTokenInput) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Speichern")
                        }
                        OutlinedButton(
                            onClick = {
                                onSaveConnection(backendUrlInput, apiTokenInput)
                                onTestConnection()
                            },
                            enabled = !state.healthCheckInProgress,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (state.healthCheckInProgress) "Prüft …" else "Testen")
                        }
                    }
                    state.health?.let { health ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Verbunden • Version ${health.version.ifBlank { "-" }} • ${health.devicesKnown} Geräte",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    state.healthCheckError?.let { errorMsg ->
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = "Hinweis: Das API-Token wird verschlüsselt im Android Keystore gespeichert. Für den Fernzugriff wird HTTPS (z. B. über Tailscale) empfohlen; HTTP sollte nur im eigenen Heimnetz genutzt werden.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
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
    }

    if (showManualDialog) {
        ManualDeviceDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { ip, room ->
                showManualDialog = false
                onAddManualDevice(ip, room)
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
    onRemoveManual: (() -> Unit)?,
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
                onRemoveManual?.let { remove ->
                    IconButton(onClick = remove, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Entfernen")
                    }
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
private fun ManualDeviceDialog(
    onDismiss: () -> Unit,
    onConfirm: (ip: String, room: String?) -> Unit,
) {
    var ip by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lautsprecher per IP hinzufügen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text("IP-Adresse") },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Raumname (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(ip, room) },
                enabled = ip.isNotBlank(),
            ) {
                Text("Hinzufügen")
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
