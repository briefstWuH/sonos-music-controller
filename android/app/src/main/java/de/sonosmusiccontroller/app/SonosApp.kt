package de.sonosmusiccontroller.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.AppBackupManager
import de.sonosmusiccontroller.app.data.direct.DirectLocalStore
import de.sonosmusiccontroller.app.data.direct.RadioBrowserClient
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SsdpDiscovery
import de.sonosmusiccontroller.app.data.repository.SonosRepository
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.system.CallStateMonitor
import de.sonosmusiccontroller.app.system.SonosQuickSettingsTileService
import de.sonosmusiccontroller.app.system.SonosRoomsWidgetProvider
import de.sonosmusiccontroller.app.system.WidgetRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class SonosApp : Application(), ImageLoaderFactory {

    lateinit var credentialStore: SecureCredentialStore
        private set
    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var radioBrowserClient: RadioBrowserClient
        private set
    lateinit var backupManager: AppBackupManager
        private set
    lateinit var callStateMonitor: CallStateMonitor
        private set
    lateinit var repository: SonosRepository
        private set
    private lateinit var appImageLoader: ImageLoader

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        credentialStore = SecureCredentialStore(this)
        okHttpClient = NetworkClientFactory.createOkHttpClient()
        val soapClient = SonosSoapClient(okHttpClient)
        val ssdpDiscovery = SsdpDiscovery(this)
        val amazonClient = AmazonSmapiClient(okHttpClient, soapClient, credentialStore)
        val localStore = DirectLocalStore(this)
        radioBrowserClient = RadioBrowserClient(okHttpClient)
        backupManager = AppBackupManager()
        repository = SonosRepository(
            okHttpClient = okHttpClient,
            soapClient = soapClient,
            ssdpDiscovery = ssdpDiscovery,
            amazonClient = amazonClient,
            localStore = localStore,
            credentialStore = credentialStore,
            radioBrowserClient = radioBrowserClient,
            backupManager = backupManager,
        )
        callStateMonitor = CallStateMonitor(
            context = this,
            onPausePlaying = {
                appScope.launch(Dispatchers.IO) {
                    val paused = repository.pausePlayingSpeakersForCall()
                    callStateMonitor.recordPausedDevices(paused)
                }
            },
            onResume = { ids ->
                appScope.launch(Dispatchers.IO) {
                    repository.resumeSpeakersAfterCall(ids)
                }
            },
        )
        appImageLoader = NetworkClientFactory.createImageLoader(this, okHttpClient)

        createNotificationChannel()

        appScope.launch {
            repository.activeStatus.collectLatest { status ->
                WidgetRuntime.updateStatusWidgets(this@SonosApp, status)
                SonosRoomsWidgetProvider.updateAll(
                    this@SonosApp,
                    repository.devices.value,
                    repository.currentDeviceId(),
                )
                SonosQuickSettingsTileService.requestUpdate(this@SonosApp)
            }
        }
        appScope.launch {
            repository.devices.collectLatest { devices ->
                SonosRoomsWidgetProvider.updateAll(
                    this@SonosApp,
                    devices,
                    repository.currentDeviceId(),
                )
            }
        }
        appScope.launch {
            repository.preferences.collectLatest { prefs ->
                callStateMonitor.updateConfig(prefs.autoPauseOnCall, prefs.resumeAfterCall)
            }
        }
    }

    override fun newImageLoader(): ImageLoader = appImageLoader

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                MEDIA_NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val MEDIA_NOTIFICATION_CHANNEL_ID = "sonos_remote_playback"
    }
}
