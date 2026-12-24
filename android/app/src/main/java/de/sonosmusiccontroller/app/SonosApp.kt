package de.sonosmusiccontroller.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.DirectLocalStore
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SsdpDiscovery
import de.sonosmusiccontroller.app.data.repository.SonosRepository
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.system.SonosAppWidgetProvider
import de.sonosmusiccontroller.app.system.SonosQuickSettingsTileService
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
        repository = SonosRepository(
            okHttpClient = okHttpClient,
            soapClient = soapClient,
            ssdpDiscovery = ssdpDiscovery,
            amazonClient = amazonClient,
            localStore = localStore,
            credentialStore = credentialStore,
        )
        appImageLoader = NetworkClientFactory.createImageLoader(this, okHttpClient)

        createNotificationChannel()

        appScope.launch {
            repository.activeStatus.collectLatest { status ->
                SonosAppWidgetProvider.updateAll(this@SonosApp, status)
                SonosQuickSettingsTileService.requestUpdate(this@SonosApp)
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
