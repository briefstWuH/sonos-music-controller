package de.sonosmusiccontroller.app.system

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import coil.imageLoader
import coil.request.ImageRequest
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import de.sonosmusiccontroller.app.MainActivity
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.repository.SonosRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

/**
 * Remote Media3 MediaSessionService ohne lokale Audiowiedergabe und ohne permanenten Wakelock.
 * Spiegelt den aktiven Sonos-Lautsprecher in Benachrichtigung & Sperrbildschirm und leitet
 * Steuerbefehle an das Sonos-Backend weiter.
 */
@OptIn(UnstableApi::class)
class RemoteSonosMediaService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var remotePlayer: SonosRemotePlayer? = null
    private var lastArtworkUrl: String? = null
    private var cachedArtworkBytes: ByteArray? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as SonosApp
        val player = SonosRemotePlayer(
            looper = Looper.getMainLooper(),
            repository = app.repository,
            scope = serviceScope,
        )
        remotePlayer = player

        val sessionIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setId("sonos_remote_session")
            .setSessionActivity(pendingIntent)
            .build()

        serviceScope.launch {
            app.repository.activeStatus.collectLatest { status ->
                val resolvedArt = UrlUtils.resolveMediaUrl(
                    status?.currentTrack?.albumArtUrl,
                    app.credentialStore.current().backendUrl,
                )
                if (resolvedArt != lastArtworkUrl) {
                    lastArtworkUrl = resolvedArt
                    cachedArtworkBytes = if (resolvedArt != null) {
                        loadArtworkBytes(resolvedArt)
                    } else {
                        null
                    }
                }
                player.updateStatus(status, cachedArtworkBytes)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = remotePlayer
        if (player == null || !player.playWhenReady) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        remotePlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun loadArtworkBytes(url: String): ByteArray? {
        return runCatching {
            val request = ImageRequest.Builder(this)
                .data(url)
                .size(512, 512)
                .allowHardware(false)
                .build()
            val drawable = imageLoader.execute(request).drawable ?: return null
            val bitmap = drawable.toBitmap()
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, stream)
            stream.toByteArray()
        }.getOrNull()
    }

    private class SonosRemotePlayer(
        looper: Looper,
        private val repository: SonosRepository,
        private val scope: CoroutineScope,
    ) : SimpleBasePlayer(looper) {

        private val mainHandler = Handler(looper)
        private var currentStatus: DeviceStatus? = null
        private var artworkBytes: ByteArray? = null

        fun updateStatus(status: DeviceStatus?, artwork: ByteArray?) {
            mainHandler.post {
                currentStatus = status
                artworkBytes = artwork
                invalidateState()
            }
        }

        override fun getState(): State {
            val status = currentStatus
            val track = status?.currentTrack
            val isPlaying = status?.isPlaying == true
            val canSeek = track?.canSeek == true
            val commands = Player.Commands.Builder()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_STOP)
                .add(Player.COMMAND_SEEK_TO_NEXT)
                .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_METADATA)
                .add(Player.COMMAND_GET_DEVICE_VOLUME)
                .add(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
                .add(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
                .add(Player.COMMAND_GET_VOLUME)
                .apply {
                    if (canSeek) {
                        add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    }
                }
                .build()

            val title = track?.title?.takeIf { it.isNotBlank() }
                ?: status?.roomName?.takeIf { it.isNotBlank() }
                ?: "Sonos Musik"
            val artist = buildString {
                if (!track?.artist.isNullOrBlank()) append(track?.artist)
                val room = status?.roomName.orEmpty()
                if (room.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(room)
                }
            }

            val metadata = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifBlank { null })
                .setAlbumTitle(track?.album?.ifBlank { null })
                .apply {
                    artworkBytes?.let {
                        setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    }
                }
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(status?.deviceId ?: "sonos_active")
                .setMediaMetadata(metadata)
                .build()

            val durationUs = if ((track?.durationSeconds ?: 0) > 0) {
                track!!.durationSeconds * 1_000_000L
            } else {
                C.TIME_UNSET
            }

            val itemData = MediaItemData.Builder(mediaItem.mediaId)
                .setMediaItem(mediaItem)
                .setMediaMetadata(metadata)
                .setDurationUs(durationUs)
                .setIsSeekable(canSeek)
                .build()

            val playbackState = when {
                status == null -> Player.STATE_IDLE
                status.transportState.equals("TRANSITIONING", ignoreCase = true) -> Player.STATE_BUFFERING
                status.transportState.equals("PLAYING", ignoreCase = true) -> Player.STATE_READY
                status.transportState.equals("PAUSED_PLAYBACK", ignoreCase = true) -> Player.STATE_READY
                else -> Player.STATE_IDLE
            }

            val deviceInfo = DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE)
                .setMinVolume(0)
                .setMaxVolume(100)
                .build()

            val positionMs = (track?.positionSeconds ?: 0).coerceAtLeast(0) * 1000L

            return State.Builder()
                .setAvailableCommands(commands)
                .setPlayWhenReady(isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(playbackState)
                .setPlaylist(listOf(itemData))
                .setCurrentMediaItemIndex(0)
                .setContentPositionMs(PositionSupplier.getConstant(positionMs))
                .setDeviceInfo(deviceInfo)
                .setDeviceVolume((status?.volume ?: 0).coerceIn(0, 100))
                .setIsDeviceMuted(status?.mute == true)
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    if (playWhenReady) repository.play(deviceId) else repository.pause(deviceId)
                }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) { repository.stop(deviceId) }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: @Player.Command Int,
        ): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    when (seekCommand) {
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        -> repository.next(deviceId)

                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        -> repository.previous(deviceId)

                        else -> repository.seek(deviceId, (positionMs / 1000L).toInt())
                    }
                }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) {
                    repository.setVolume(deviceId, deviceVolume.coerceIn(0, 100))
                }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) { repository.stepVolume(deviceId, 3) }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) { repository.stepVolume(deviceId, -3) }
            }
            return Futures.immediateVoidFuture()
        }

        override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
            val deviceId = repository.currentDeviceId()
            if (deviceId.isNotBlank()) {
                scope.launch(Dispatchers.IO) { repository.setMute(deviceId, muted) }
            }
            return Futures.immediateVoidFuture()
        }
    }
}
