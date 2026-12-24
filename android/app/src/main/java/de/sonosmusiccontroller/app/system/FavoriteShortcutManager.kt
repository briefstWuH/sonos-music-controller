package de.sonosmusiccontroller.app.system

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import de.sonosmusiccontroller.app.MainActivity
import de.sonosmusiccontroller.app.R
import de.sonosmusiccontroller.app.data.model.FavoriteItem

object FavoriteShortcutManager {
    const val EXTRA_FAVORITE_ID = "extra_favorite_id"
    const val EXTRA_FAVORITE_SOURCE = "extra_favorite_source"
    const val EXTRA_TAB = "extra_tab"

    fun updateShortcuts(context: Context, favorites: List<FavoriteItem>) {
        val topFavorites = favorites
            .filter { it.playable }
            .sortedByDescending { it.isQuickTile }
            .take(4)

        val shortcuts = topFavorites.mapIndexed { index, fav ->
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

        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }
}
