package de.sonosmusiccontroller.app.system

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import de.sonosmusiccontroller.app.MainActivity
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.SonosScene

object FavoriteShortcutManager {
    const val EXTRA_FAVORITE_ID = "extra_favorite_id"
    const val EXTRA_FAVORITE_SOURCE = "extra_favorite_source"
    const val EXTRA_SCENE_ID = "extra_scene_id"
    const val EXTRA_TAB = "extra_tab"

    private const val MAX_SHORTCUTS = 4
    private const val MAX_SCENE_SHORTCUTS = 2

    fun updateShortcuts(
        context: Context,
        favorites: List<FavoriteItem>,
        scenes: List<SonosScene> = emptyList(),
    ) {
        val selectedScenes = scenes
            .filter { it.id.isNotBlank() && it.name.isNotBlank() }
            .take(MAX_SCENE_SHORTCUTS)
        val favoriteSlots = (MAX_SHORTCUTS - selectedScenes.size).coerceAtLeast(0)

        val topFavorites = favorites
            .filter { it.playable }
            .sortedByDescending { it.isQuickTile }
            .take(favoriteSlots)

        val favoriteShortcuts = topFavorites.mapIndexed { index, fav ->
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(EXTRA_FAVORITE_ID, fav.id)
                putExtra(EXTRA_FAVORITE_SOURCE, fav.source)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ShortcutInfoCompat.Builder(context, "fav_${fav.source}_${fav.id.take(40)}_$index")
                .setShortLabel(fav.title.take(24).ifBlank { "Favorit" })
                .setLongLabel(fav.title.take(50).ifBlank { "Sonos Favorit" })
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_play))
                .setIntent(intent)
                .build()
        }

        val sceneShortcuts = selectedScenes.mapIndexed { index, scene ->
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(EXTRA_SCENE_ID, scene.id)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            ShortcutInfoCompat.Builder(context, "scene_${scene.id.take(40)}_$index")
                .setShortLabel(scene.name.take(24).ifBlank { "Szene" })
                .setLongLabel(scene.name.take(50).ifBlank { "Sonos Szene" })
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_play))
                .setIntent(intent)
                .build()
        }

        val shortcuts = (favoriteShortcuts + sceneShortcuts).take(MAX_SHORTCUTS)
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }
}
