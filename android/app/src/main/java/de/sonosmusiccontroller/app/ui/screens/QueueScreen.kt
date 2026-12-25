package de.sonosmusiccontroller.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.util.Locale
import de.sonosmusiccontroller.app.ui.components.ArtworkImage
import de.sonosmusiccontroller.app.ui.components.EmptyStateCard
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.MainUiState

@Composable
fun QueueScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onPlayItem: (Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueue: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLoadMore: (() -> Unit)? = null,
    onFilterChange: ((String) -> Unit)? = null,
    onToggleShuffle: (() -> Unit)? = null,
    onCycleRepeat: (() -> Unit)? = null,
) {
    var showSaveDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var filterVisible by remember { mutableStateOf(state.queueFilterQuery.isNotBlank()) }
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    val itemHeightPx = with(LocalDensity.current) { 78.dp.toPx() }

    val filterQuery = state.queueFilterQuery.trim()
    val isFilterActive = filterQuery.isNotEmpty()
    val displayedItems = remember(state.queueItems, filterQuery) {
        if (filterQuery.isEmpty()) {
            state.queueItems
        } else {
            state.queueItems.filter { item ->
                item.title.contains(filterQuery, ignoreCase = true) ||
                    item.artist.contains(filterQuery, ignoreCase = true) ||
                    item.album.contains(filterQuery, ignoreCase = true)
            }
        }
    }
    val countLabel = if (state.queueTotal > state.queueItems.size) {
        "${state.queueItems.size} von ${state.queueTotal} Titeln"
    } else {
        "${state.queueItems.size} Titel"
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Warteschlange",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${state.activeDevice?.name ?: "Kein Raum"} • $countLabel",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row {
                if (onFilterChange != null) {
                    IconButton(
                        onClick = {
                            if (filterVisible) {
                                filterVisible = false
                                onFilterChange("")
                            } else {
                                filterVisible = true
                            }
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = if (filterVisible) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (filterVisible) "Filter schließen" else "Warteschlange filtern",
                        )
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Aktualisieren")
                }
                IconButton(
                    onClick = { showSaveDialog = true },
                    enabled = state.queueItems.isNotEmpty(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = "Als Playlist speichern")
                }
                IconButton(
                    onClick = { showClearDialog = true },
                    enabled = state.queueItems.isNotEmpty(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Warteschlange leeren")
                }
            }
        }

        if (onToggleShuffle != null || onCycleRepeat != null) {
            val shuffleActive = state.activeStatus?.shuffle ?: false
            val repeatMode = state.activeStatus?.repeat?.uppercase(Locale.ROOT) ?: "OFF"
            val repeatActive = repeatMode != "OFF"
            val repeatIcon = if (repeatMode == "ONE") {
                Icons.Rounded.RepeatOne
            } else {
                Icons.Rounded.Repeat
            }
            val repeatLabel = when (repeatMode) {
                "ALL" -> "Wiederholen: Alle"
                "ONE" -> "Wiederholen: Titel"
                else -> "Wiederholen"
            }
            val repeatStateLabel = when (repeatMode) {
                "ALL" -> "Alle"
                "ONE" -> "Ein Titel"
                else -> "Aus"
            }
            val controlsEnabled = state.activeStatus != null

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onToggleShuffle != null) {
                    FilterChip(
                        selected = shuffleActive,
                        onClick = onToggleShuffle,
                        enabled = controlsEnabled,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                        label = {
                            Text(
                                text = "Zufall",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.semantics {
                            stateDescription = if (shuffleActive) "An" else "Aus"
                        },
                    )
                }
                if (onCycleRepeat != null) {
                    FilterChip(
                        selected = repeatActive,
                        onClick = onCycleRepeat,
                        enabled = controlsEnabled,
                        leadingIcon = {
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                        label = {
                            Text(
                                text = repeatLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.semantics {
                            stateDescription = repeatStateLabel
                        },
                    )
                }
            }
        }

        if (filterVisible && onFilterChange != null) {
            OutlinedTextField(
                value = state.queueFilterQuery,
                onValueChange = onFilterChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("Nach Titel, Interpret oder Album filtern …") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.queueFilterQuery.isNotEmpty()) {
                        IconButton(onClick = { onFilterChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Filter leeren")
                        }
                    }
                },
            )
        }

        when {
            state.queueLoading && state.queueItems.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            state.queueItems.isEmpty() -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        title = "Warteschlange ist leer",
                        message = "Füge Titel, Alben oder Playlists aus der Suche oder Bibliothek hinzu.",
                    )
                }
            }
            displayedItems.isEmpty() -> {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.Search,
                        title = "Keine passenden Titel",
                        message = "Für „$filterQuery“ wurden in der Warteschlange keine Titel gefunden.",
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = displayedItems,
                        key = { idx, item -> "${item.uri}_${item.title}_${item.index}_$idx" },
                    ) { listIdx, item ->
                        val isDragging = !isFilterActive && draggedIndex == listIdx
                        val containerColor = if (item.isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }

                        val dragModifier = if (!isFilterActive) {
                            Modifier.pointerInput(state.queueItems.size, listIdx) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggedIndex = listIdx
                                        dragDeltaY = 0f
                                    },
                                    onDragCancel = {
                                        draggedIndex = null
                                        dragDeltaY = 0f
                                    },
                                    onDragEnd = {
                                        val from = draggedIndex
                                        if (from != null) {
                                            val offsetSteps = (dragDeltaY / itemHeightPx).toInt()
                                            val target = (from + offsetSteps).coerceIn(0, state.queueItems.lastIndex)
                                            if (target != from) {
                                                onReorder(state.queueItems[from].index, state.queueItems[target].index)
                                            }
                                        }
                                        draggedIndex = null
                                        dragDeltaY = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        dragDeltaY += dragAmount.y
                                    },
                                )
                            }
                        } else {
                            Modifier
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragDeltaY else 0f
                                    scaleX = if (isDragging) 1.02f else 1f
                                    scaleY = if (isDragging) 1.02f else 1f
                                    shadowElevation = if (isDragging) 12f else 0f
                                }
                                .clickable { onPlayItem(item.index) }
                                .then(dragModifier),
                            shape = RoundedCornerShape(14.dp),
                            color = containerColor,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (item.isCurrent) Icons.Rounded.GraphicEq else Icons.Rounded.DragHandle,
                                    contentDescription = if (isFilterActive) {
                                        "Verschieben bei aktivem Filter deaktiviert"
                                    } else {
                                        "Gedrückt halten zum Verschieben"
                                    },
                                    tint = when {
                                        item.isCurrent -> MaterialTheme.colorScheme.primary
                                        isFilterActive -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                ArtworkImage(
                                    rawUrl = item.albumArtUrl,
                                    contentDescription = item.title,
                                    cornerRadius = 8.dp,
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = if (item.isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            item.artist.ifBlank { null },
                                            Formatters.formatDuration(item.durationSeconds).takeIf { item.durationSeconds > 0 },
                                        ).joinToString(" • ").ifBlank { "Titel ${item.index + 1}" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (listIdx > 0) {
                                    IconButton(
                                        onClick = {
                                            if (!isFilterActive) {
                                                onReorder(item.index, state.queueItems[listIdx - 1].index)
                                            }
                                        },
                                        enabled = !isFilterActive,
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.ArrowUpward,
                                            contentDescription = "Nach oben",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                if (listIdx < displayedItems.lastIndex) {
                                    IconButton(
                                        onClick = {
                                            if (!isFilterActive) {
                                                onReorder(item.index, state.queueItems[listIdx + 1].index)
                                            }
                                        },
                                        enabled = !isFilterActive,
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.ArrowDownward,
                                            contentDescription = "Nach unten",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveItem(item.index) },
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Entfernen",
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (!isFilterActive && state.queueItems.size < state.queueTotal && onLoadMore != null) {
                        item(key = "queue_load_more") {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !state.queueLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (state.queueLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Lädt …")
                                } else {
                                    Text("Weitere Titel laden")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Warteschlange speichern") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name der Playlist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        onSaveQueue(title)
                    },
                    enabled = title.isNotBlank(),
                ) {
                    Text("Speichern")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Abbrechen")
                }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Warteschlange leeren?") },
            text = { Text("Alle Titel werden aus der aktuellen Warteschlange entfernt.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDialog = false
                        onClearQueue()
                    },
                ) {
                    Text("Leeren")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Abbrechen")
                }
            },
        )
    }
}
