package de.sonosmusiccontroller.app.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.ui.components.AmazonStatusCard
import de.sonosmusiccontroller.app.ui.components.EmptyStateCard
import de.sonosmusiccontroller.app.ui.format.Formatters
import de.sonosmusiccontroller.app.ui.state.MainUiState

@Composable
fun SearchScreen(
    state: MainUiState,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSearch: () -> Unit,
    onBeginAmazonAuth: () -> Unit,
    onCompleteAmazonAuth: () -> Unit,
    onLogoutAmazonAuth: () -> Unit,
    onDismissAmazonBanner: () -> Unit,
    onShowAmazonBanner: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenBrowseItem: (MusicItem) -> Unit,
    onPopBrowse: () -> Unit,
    onPlayItem: (MusicItem, String, Boolean) -> Unit,
    onAddFavorite: (MusicItem) -> Unit,
    modifier: Modifier = Modifier,
    onPlayTrackInContext: ((MusicItem, MusicItem) -> Unit)? = null,
) {
    val activeBrowseLevel = state.browseStack.lastOrNull()
    if (activeBrowseLevel != null) {
        BrowseDetailScreen(
            level = activeBrowseLevel,
            onBack = onPopBrowse,
            onOpenContainer = onOpenBrowseItem,
            onPlayItem = onPlayItem,
            onAddFavorite = onAddFavorite,
            onPlayTrackInContext = onPlayTrackInContext,
            modifier = modifier,
        )
        return
    }

    val showAmazonBanner = !state.amazonAuth.authenticated || !state.preferences.amazonBannerDismissed

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Suche",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (!showAmazonBanner) {
                    IconButton(onClick = onShowAmazonBanner) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = "Amazon-Status anzeigen",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (showAmazonBanner) {
            item {
                AmazonStatusCard(
                    status = state.amazonAuth,
                    busy = state.amazonAuthBusy,
                    onBeginAuth = onBeginAmazonAuth,
                    onCompleteAuth = onCompleteAmazonAuth,
                    onLogout = onLogoutAmazonAuth,
                    onOpenPendingUrl = onOpenUrl,
                    onDismiss = if (state.amazonAuth.authenticated) onDismissAmazonBanner else null,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }

        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                placeholder = { Text("Titel, Alben, Playlists, Podcasts …") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Suche leeren")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.searchCategories, key = { it }) { cat ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(Formatters.categoryLabel(cat)) },
                    )
                }
            }
        }

        when {
            state.searchLoading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            state.searchError != null -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.Search,
                        title = "Suche fehlgeschlagen",
                        message = state.searchError,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            state.searchResults.isNotEmpty() -> {
                items(state.searchResults, key = { "${it.service}_${it.id}" }) { item ->
                    MusicItemRow(
                        item = item,
                        onRowClick = {
                            if (item.canEnumerate) onOpenBrowseItem(item) else onPlayItem(item, "play_now", false)
                        },
                        onPlayNow = { onPlayItem(item, "play_now", false) },
                        onPlayNext = { onPlayItem(item, "play_next", false) },
                        onAddToQueue = { onPlayItem(item, "add_to_queue", false) },
                        onAddFavorite = { onAddFavorite(item) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            state.searchPerformed -> {
                item {
                    EmptyStateCard(
                        icon = Icons.Rounded.Search,
                        title = "Keine Treffer",
                        message = "Für „${state.searchQuery}“ wurden keine Ergebnisse gefunden.",
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            else -> {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Spacer(Modifier.height(4.dp))
                        EmptyStateCard(
                            icon = Icons.Rounded.Search,
                            title = "Amazon Music durchsuchen",
                            message = "Gib einen Suchbegriff ein und wähle bei Bedarf eine Kategorie wie Titel, Alben, Playlists oder Podcasts.",
                        )
                    }
                }
            }
        }
    }
}
