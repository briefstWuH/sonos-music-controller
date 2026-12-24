package de.sonosmusiccontroller.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.sonosmusiccontroller.app.system.FavoriteShortcutManager
import de.sonosmusiccontroller.app.system.RemoteSonosMediaService
import de.sonosmusiccontroller.app.ui.navigation.SonosAppShell
import de.sonosmusiccontroller.app.ui.state.SonosViewModel
import de.sonosmusiccontroller.app.ui.theme.SonosMusicTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SonosViewModel by viewModels()
    private var pendingTabRoute by mutableStateOf<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Media notification optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        startRemoteMediaServiceSafely()
        handleIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            SonosMusicTheme(
                themeMode = state.preferences.themeMode,
                dynamicColor = state.preferences.dynamicColor,
            ) {
                SonosAppShell(
                    state = state,
                    viewModel = viewModel,
                    initialTabRoute = pendingTabRoute,
                    onTabConsumed = { pendingTabRoute = null },
                    onOpenUrl = ::openInCustomTab,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.onForegroundChanged(true)
    }

    override fun onStop() {
        viewModel.onForegroundChanged(false)
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                viewModel.stepVolume(3, showHud = true)
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                viewModel.stepVolume(-3, showHud = true)
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val favId = intent.getStringExtra(FavoriteShortcutManager.EXTRA_FAVORITE_ID)
        if (!favId.isNullOrBlank()) {
            val source = intent.getStringExtra(FavoriteShortcutManager.EXTRA_FAVORITE_SOURCE) ?: "custom"
            viewModel.playFavoriteById(favId, source)
            intent.removeExtra(FavoriteShortcutManager.EXTRA_FAVORITE_ID)
        }
        val extraTab = intent.getStringExtra(FavoriteShortcutManager.EXTRA_TAB)
        if (!extraTab.isNullOrBlank()) {
            pendingTabRoute = extraTab
            intent.removeExtra(FavoriteShortcutManager.EXTRA_TAB)
        }
        val data: Uri? = intent.data
        if (data != null && data.scheme == "sonoscontroller" && data.host == "open") {
            data.getQueryParameter("tab")?.let { pendingTabRoute = it }
            data.getQueryParameter("favorite_id")?.let { id ->
                val src = data.getQueryParameter("source") ?: "custom"
                viewModel.playFavoriteById(id, src)
            }
            intent.data = null
        }
    }

    private fun openInCustomTab(rawUrl: String) {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return
        runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            customTabsIntent.launchUrl(this, uri)
        }.onFailure {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun startRemoteMediaServiceSafely() {
        runCatching {
            val intent = Intent(this, RemoteSonosMediaService::class.java)
            startService(intent)
        }
    }
}
