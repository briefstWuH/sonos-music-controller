package de.sonosmusiccontroller.app

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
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
import androidx.lifecycle.lifecycleScope
import de.sonosmusiccontroller.app.system.FavoriteShortcutManager
import de.sonosmusiccontroller.app.system.NfcSonosHelper
import de.sonosmusiccontroller.app.system.RemoteSonosMediaService
import de.sonosmusiccontroller.app.ui.navigation.SonosAppShell
import de.sonosmusiccontroller.app.ui.state.SonosViewModel
import de.sonosmusiccontroller.app.ui.theme.SonosMusicTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val viewModel: SonosViewModel by viewModels()
    private var pendingTabRoute by mutableStateOf<String?>(null)

    private val nfcAdapter: NfcAdapter? by lazy { NfcAdapter.getDefaultAdapter(this) }
    private var isActivityResumed: Boolean = false
    private var nfcForegroundDispatchActive: Boolean = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Media notification optional */ }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = viewModel.exportBackupJson()
                    contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("Ausgabestream konnte nicht geöffnet werden.")
                }
            }
            if (result.isSuccess) {
                viewModel.showExternalMessage(getString(R.string.backup_export_success))
            } else {
                viewModel.showExternalMessage(getString(R.string.backup_export_error))
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("Eingabestream konnte nicht geöffnet werden.")
                }
            }
            result
                .onSuccess { text -> viewModel.onBackupFileLoaded(text) }
                .onFailure {
                    viewModel.showExternalMessage(getString(R.string.backup_import_read_error))
                }
        }
    }

    private val phoneStatePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.updateCallPermissionGranted(granted)
        if (granted) {
            viewModel.setAutoPauseOnCall(true)
        } else {
            viewModel.setAutoPauseOnCall(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        startRemoteMediaServiceSafely()
        observeNfcWriteMode()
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
                    onRequestExportBackup = ::launchBackupExport,
                    onRequestImportBackup = ::launchBackupImport,
                    onRequestAutoPauseOnCall = ::requestAutoPauseOnCall,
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

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        viewModel.updateCallPermissionGranted(hasPhoneStatePermission())
        updateNfcForegroundDispatch()
    }

    override fun onPause() {
        isActivityResumed = false
        disableNfcForegroundDispatch()
        super.onPause()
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

    fun launchBackupExport() {
        exportBackupLauncher.launch("sonos-backup.json")
    }

    fun launchBackupImport() {
        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
    }

    fun requestAutoPauseOnCall(enabled: Boolean) {
        if (!enabled) {
            viewModel.setAutoPauseOnCall(false)
            return
        }
        if (hasPhoneStatePermission()) {
            viewModel.updateCallPermissionGranted(true)
            viewModel.setAutoPauseOnCall(true)
        } else {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    private fun observeNfcWriteMode() {
        lifecycleScope.launch {
            viewModel.uiState
                .map { it.nfcWritePendingAction != null }
                .distinctUntilChanged()
                .collect {
                    updateNfcForegroundDispatch()
                }
        }
    }

    private fun updateNfcForegroundDispatch() {
        val adapter = nfcAdapter ?: return
        val shouldEnable = isActivityResumed && viewModel.uiState.value.nfcWritePendingAction != null
        if (shouldEnable && !nfcForegroundDispatchActive) {
            val targetIntent = Intent(this, javaClass).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getActivity(this, 0, targetIntent, flags)
            runCatching {
                adapter.enableForegroundDispatch(this, pendingIntent, null, null)
                nfcForegroundDispatchActive = true
            }
        } else if (!shouldEnable && nfcForegroundDispatchActive) {
            disableNfcForegroundDispatch()
        }
    }

    private fun disableNfcForegroundDispatch() {
        if (!nfcForegroundDispatchActive) return
        val adapter = nfcAdapter
        if (adapter != null) {
            runCatching { adapter.disableForegroundDispatch(this) }
        }
        nfcForegroundDispatchActive = false
    }

    private fun extractNfcTag(intent: Intent): Tag? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        val pendingNfcAction = viewModel.uiState.value.nfcWritePendingAction
        val nfcTag = extractNfcTag(intent)
        if (pendingNfcAction != null && nfcTag != null) {
            intent.removeExtra(NfcAdapter.EXTRA_TAG)
            lifecycleScope.launch {
                val writeResult = withContext(Dispatchers.IO) {
                    val uri = NfcSonosHelper.buildUri(pendingNfcAction)
                    NfcSonosHelper.writeNdefUriToTag(nfcTag, uri)
                }
                viewModel.onNfcTagWritten(writeResult)
            }
            return
        }

        val favId = intent.getStringExtra(FavoriteShortcutManager.EXTRA_FAVORITE_ID)
        if (!favId.isNullOrBlank()) {
            val source = intent.getStringExtra(FavoriteShortcutManager.EXTRA_FAVORITE_SOURCE) ?: "custom"
            viewModel.playFavoriteById(favId, source)
            intent.removeExtra(FavoriteShortcutManager.EXTRA_FAVORITE_ID)
        }

        val sceneId = intent.getStringExtra(FavoriteShortcutManager.EXTRA_SCENE_ID)
        if (!sceneId.isNullOrBlank()) {
            viewModel.runSceneById(sceneId)
            intent.removeExtra(FavoriteShortcutManager.EXTRA_SCENE_ID)
        }

        val extraTab = intent.getStringExtra(FavoriteShortcutManager.EXTRA_TAB)
        if (!extraTab.isNullOrBlank()) {
            pendingTabRoute = extraTab
            intent.removeExtra(FavoriteShortcutManager.EXTRA_TAB)
        }

        val nfcUri = NfcSonosHelper.extractUriFromNfcIntent(intent)
        if (!nfcUri.isNullOrBlank()) {
            NfcSonosHelper.parseUri(nfcUri)?.let { action ->
                viewModel.handleDeepLinkAction(action)
            }
            intent.removeExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
            intent.data = null
            return
        }

        val data: Uri? = intent.data
        if (data != null && data.scheme == NfcSonosHelper.SCHEME && data.host == NfcSonosHelper.HOST) {
            data.getQueryParameter("tab")?.let { pendingTabRoute = it }
            val parsedAction = NfcSonosHelper.parseUri(data.toString())
            if (parsedAction != null) {
                viewModel.handleDeepLinkAction(parsedAction)
            }
            intent.data = null
        }
    }

    private fun hasPhoneStatePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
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
