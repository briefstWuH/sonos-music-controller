package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.ui.format.Formatters
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundSettingsSheet(
    roomName: String,
    sound: SoundSettings?,
    onDismiss: () -> Unit,
    onUpdateSound: (bass: Int?, treble: Int?, loudness: Boolean?, balance: Int?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Klangsteuerung",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = roomName.ifBlank { "Aktiver Lautsprecher" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sound?.supportsAny == true) {
                    TextButton(
                        onClick = {
                            onUpdateSound(
                                if (sound.supportsBass) 0 else null,
                                if (sound.supportsTreble) 0 else null,
                                if (sound.supportsLoudness) true else null,
                                if (sound.supportsBalance) 0 else null,
                            )
                        }
                    ) {
                        Text("Zurücksetzen")
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            SoundSettingsControls(
                sound = sound,
                onUpdateSound = onUpdateSound,
            )

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun SoundSettingsControls(
    sound: SoundSettings?,
    onUpdateSound: (bass: Int?, treble: Int?, loudness: Boolean?, balance: Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sound == null || !sound.supportsAny) {
            Text(
                text = "Für diesen Lautsprecher sind aktuell keine Klangregler verfügbar.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        if (sound.supportsBass) {
            var bass by remember(sound.bass) { mutableFloatStateOf((sound.bass ?: 0).toFloat()) }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Bass", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (bass.roundToInt() > 0) "+${bass.roundToInt()}" else "${bass.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = bass,
                    onValueChange = { bass = it },
                    onValueChangeFinished = { onUpdateSound(bass.roundToInt(), null, null, null) },
                    valueRange = -10f..10f,
                    steps = 19,
                )
            }
        }

        if (sound.supportsTreble) {
            var treble by remember(sound.treble) { mutableFloatStateOf((sound.treble ?: 0).toFloat()) }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Höhen", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (treble.roundToInt() > 0) "+${treble.roundToInt()}" else "${treble.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = treble,
                    onValueChange = { treble = it },
                    onValueChangeFinished = { onUpdateSound(null, treble.roundToInt(), null, null) },
                    valueRange = -10f..10f,
                    steps = 19,
                )
            }
        }

        if (sound.supportsBalance) {
            var balance by remember(sound.balance) { mutableFloatStateOf((sound.balance ?: 0).toFloat()) }
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Balance", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = Formatters.formatBalance(balance.roundToInt()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Slider(
                    value = balance,
                    onValueChange = { balance = it },
                    onValueChangeFinished = { onUpdateSound(null, null, null, balance.roundToInt()) },
                    valueRange = -100f..100f,
                )
            }
        }

        if (sound.supportsLoudness) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Loudness", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Voller Klang bei niedriger Lautstärke",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = sound.loudness == true,
                    onCheckedChange = { checked -> onUpdateSound(null, null, checked, null) },
                )
            }
        }
    }
}
