package de.sonosmusiccontroller.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.RadioBrowserStation
import de.sonosmusiccontroller.app.ui.format.Formatters

private val RADIO_COUNTRIES = listOf(
    "DE" to "Deutschland",
    "AT" to "Österreich",
    "CH" to "Schweiz",
    "" to "Alle",
)

private val RADIO_TAGS = listOf(
    "" to "Alle",
    "news" to "Nachrichten",
    "pop" to "Pop",
    "rock" to "Rock",
    "jazz" to "Jazz",
    "classical" to "Klassik",
    "electronic" to "Elektro",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadioBrowserSheet(
    query: String,
    countryCode: String,
    tag: String,
    results: List<RadioBrowserStation>,
    loading: Boolean,
    error: String?,
    onQueryChange: (String) -> Unit,
    onCountryChange: (String) -> Unit,
    onTagChange: (String) -> Unit,
    onSearch: () -> Unit,
    onLoadTop: () -> Unit,
    onPreview: (RadioBrowserStation) -> Unit,
    onSave: (RadioBrowserStation) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Radiosender entdecken",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Schließen")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Sender suchen …") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Eingabe leeren")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                )
                Button(
                    onClick = onSearch,
                    enabled = !loading,
                ) {
                    Text("Suchen")
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RADIO_COUNTRIES, key = { "country_${it.first}" }) { (code, label) ->
                    FilterChip(
                        selected = countryCode.equals(code, ignoreCase = true),
                        onClick = { onCountryChange(code) },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(RADIO_TAGS, key = { "tag_${it.first}" }) { (tagValue, label) ->
                    FilterChip(
                        selected = tag.equals(tagValue, ignoreCase = true),
                        onClick = { onTagChange(tagValue) },
                        label = { Text(label) },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when {
                loading && results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                error != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.Radio,
                            title = "Sender konnten nicht geladen werden",
                            message = error,
                            actionLabel = "Erneut versuchen",
                            onAction = onLoadTop,
                        )
                    }
                }
                results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                    ) {
                        EmptyStateCard(
                            icon = Icons.Rounded.Radio,
                            title = "Keine Radiosender gefunden",
                            message = "Versuche einen anderen Suchbegriff oder wähle ein anderes Land bzw. Genre.",
                            actionLabel = "Top-Sender laden",
                            onAction = onLoadTop,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(results, key = { it.stationUuid }) { station ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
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
                                        rawUrl = station.favicon,
                                        contentDescription = station.name,
                                        cornerRadius = 10.dp,
                                        fallbackIcon = Icons.Rounded.Radio,
                                        modifier = Modifier.size(48.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = station.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val meta = listOfNotNull(
                                            Formatters.formatBitrate(station.codec, station.bitrate)
                                                .takeIf { it.isNotBlank() },
                                            station.countryCode?.trim()?.uppercase()?.takeIf { it.isNotBlank() },
                                        ).joinToString(" • ").ifBlank { "Webradio" }
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onPreview(station) },
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Sender vorhören",
                                        )
                                    }
                                    IconButton(
                                        onClick = { onSave(station) },
                                        modifier = Modifier.size(44.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.BookmarkAdd,
                                            contentDescription = "Sender speichern",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
