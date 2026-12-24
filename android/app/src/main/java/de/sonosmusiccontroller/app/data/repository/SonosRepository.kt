package de.sonosmusiccontroller.app.data.repository

import de.sonosmusiccontroller.app.data.api.ApiErrorMapper
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.api.SonosApiService
import de.sonosmusiccontroller.app.data.api.SonosEventSocket
import de.sonosmusiccontroller.app.data.api.SonosSocketEvent
import de.sonosmusiccontroller.app.data.model.AddQueueRequest
import de.sonosmusiccontroller.app.data.model.AmazonAuthBeginResponse
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.CreateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.CreateGroupRequest
import de.sonosmusiccontroller.app.data.model.CreateRadioRequest
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceListResponse
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.FavoritesResponse
import de.sonosmusiccontroller.app.data.model.HealthResponse
import de.sonosmusiccontroller.app.data.model.ImportSonosRadioResponse
import de.sonosmusiccontroller.app.data.model.LocalMediaResponse
import de.sonosmusiccontroller.app.data.model.LocalMediaScanResponse
import de.sonosmusiccontroller.app.data.model.ManualDeviceRequest
import de.sonosmusiccontroller.app.data.model.ModeRequest
import de.sonosmusiccontroller.app.data.model.MusicListResponse
import de.sonosmusiccontroller.app.data.model.MusicServicesResponse
import de.sonosmusiccontroller.app.data.model.MuteRequest
import de.sonosmusiccontroller.app.data.model.OkResponse
import de.sonosmusiccontroller.app.data.model.PlayFavoriteRequest
import de.sonosmusiccontroller.app.data.model.PlayLocalMediaRequest
import de.sonosmusiccontroller.app.data.model.PlayMusicRequest
import de.sonosmusiccontroller.app.data.model.PlayRadioRequest
import de.sonosmusiccontroller.app.data.model.PlayResult
import de.sonosmusiccontroller.app.data.model.QueueMutationResponse
import de.sonosmusiccontroller.app.data.model.QueuePlayRequest
import de.sonosmusiccontroller.app.data.model.QueueReorderRequest
import de.sonosmusiccontroller.app.data.model.QueueResponse
import de.sonosmusiccontroller.app.data.model.RadioListResponse
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlaysResponse
import de.sonosmusiccontroller.app.data.model.SaveQueueRequest
import de.sonosmusiccontroller.app.data.model.SaveQueueResponse
import de.sonosmusiccontroller.app.data.model.SeekRequest
import de.sonosmusiccontroller.app.data.model.SleepTimerRequest
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.model.UpdateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.UpdateRadioRequest
import de.sonosmusiccontroller.app.data.model.UpdateSoundRequest
import de.sonosmusiccontroller.app.data.model.ValidateRadioRequest
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.data.model.VolumeRequest
import de.sonosmusiccontroller.app.data.security.AppPreferences
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.data.security.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Zentrale Datenschicht fuer REST-API, WebSocket-Live-Events und geteilten Wiedergabezustand
 * (u. a. genutzt von ViewModel, Media3 Remote-Service, App-Widget und Quick-Settings-Tile).
 */
class SonosRepository(
    private val api: SonosApiService,
    private val credentialStore: SecureCredentialStore,
    private val eventSocket: SonosEventSocket,
) {
    val preferences: StateFlow<AppPreferences> = credentialStore.preferences
    val socketEvents: SharedFlow<SonosSocketEvent> = eventSocket.events
    val socketConnected: StateFlow<Boolean> = eventSocket.connected

    private val _activeStatus = MutableStateFlow<DeviceStatus?>(null)
    val activeStatus: StateFlow<DeviceStatus?> = _activeStatus.asStateFlow()

    private val _devices = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val devices: StateFlow<List<DeviceInfo>> = _devices.asStateFlow()

    init {
        val prefs = credentialStore.current()
        eventSocket.configure(prefs.backendUrl, prefs.apiToken, prefs.selectedDeviceId)
    }

    fun startEvents() = eventSocket.start()
    fun stopEvents() = eventSocket.stop()
    fun setForeground(foreground: Boolean) = eventSocket.setForeground(foreground)

    fun saveConnection(url: String, token: String) {
        credentialStore.updateConnection(url, token)
        val prefs = credentialStore.current()
        eventSocket.configure(prefs.backendUrl, prefs.apiToken, prefs.selectedDeviceId)
    }

    fun selectDevice(deviceId: String) {
        credentialStore.updateSelectedDeviceId(deviceId)
        eventSocket.subscribeDevice(deviceId)
    }

    fun updateThemeMode(mode: ThemeMode) = credentialStore.updateThemeMode(mode)
    fun updateDynamicColor(enabled: Boolean) = credentialStore.updateDynamicColor(enabled)

    fun publishStatus(status: DeviceStatus) {
        if (status.deviceId == credentialStore.current().selectedDeviceId ||
            credentialStore.current().selectedDeviceId.isBlank()
        ) {
            _activeStatus.value = status
        }
    }

    fun publishDevices(list: List<DeviceInfo>) {
        _devices.value = list
    }

    fun currentDeviceId(): String {
        val selected = credentialStore.current().selectedDeviceId
        if (selected.isNotBlank() && (_devices.value.isEmpty() || _devices.value.any { it.id == selected })) {
            return selected
        }
        return _devices.value.firstOrNull { it.online }?.id
            ?: _devices.value.firstOrNull()?.id
            ?: selected
    }

    private suspend inline fun <T> callApi(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(ApiErrorMapper.map(t))
        }
    }

    // Health
    suspend fun getHealth(): Result<HealthResponse> = callApi { api.getHealth() }

    // Devices & Groups
    suspend fun getDevices(): Result<DeviceListResponse> = callApi {
        api.getDevices().also { _devices.value = it.devices }
    }

    suspend fun discoverDevices(): Result<DeviceListResponse> = callApi {
        api.discoverDevices().also { _devices.value = it.devices }
    }

    suspend fun addManualDevice(ip: String, roomName: String?): Result<DeviceInfo> = callApi {
        api.addManualDevice(ManualDeviceRequest(ipAddress = ip.trim(), roomName = roomName?.trim()?.ifBlank { null }))
    }

    suspend fun removeManualDevice(deviceId: String): Result<OkResponse> = callApi {
        api.removeManualDevice(deviceId)
    }

    suspend fun getDeviceStatus(deviceId: String): Result<DeviceStatus> = callApi {
        api.getDeviceStatus(deviceId).also { publishStatus(it) }
    }

    suspend fun getSoundSettings(deviceId: String): Result<SoundSettings> = callApi {
        api.getSoundSettings(deviceId)
    }

    suspend fun updateSoundSettings(deviceId: String, request: UpdateSoundRequest): Result<SoundSettings> = callApi {
        api.updateSoundSettings(deviceId, request)
    }

    suspend fun createGroup(coordinatorId: String, memberIds: List<String>): Result<SpeakerGroup> = callApi {
        api.createGroup(CreateGroupRequest(coordinatorId = coordinatorId, memberIds = memberIds))
    }

    suspend fun removeGroupMember(coordinatorId: String, deviceId: String): Result<OkResponse> = callApi {
        api.removeGroupMember(coordinatorId, deviceId)
    }

    suspend fun setGroupVolume(coordinatorId: String, volume: Int): Result<OkResponse> = callApi {
        api.setGroupVolume(coordinatorId, VolumeRequest(volume = volume.coerceIn(0, 100)))
    }

    suspend fun setGroupMute(coordinatorId: String, mute: Boolean): Result<OkResponse> = callApi {
        api.setGroupMute(coordinatorId, MuteRequest(mute = mute))
    }

    // Playback Control
    suspend fun play(deviceId: String): Result<DeviceStatus> = callApi {
        api.play(deviceId).also { publishStatus(it) }
    }

    suspend fun pause(deviceId: String): Result<DeviceStatus> = callApi {
        api.pause(deviceId).also { publishStatus(it) }
    }

    suspend fun stop(deviceId: String): Result<DeviceStatus> = callApi {
        api.stop(deviceId).also { publishStatus(it) }
    }

    suspend fun next(deviceId: String): Result<DeviceStatus> = callApi {
        api.next(deviceId).also { publishStatus(it) }
    }

    suspend fun previous(deviceId: String): Result<DeviceStatus> = callApi {
        api.previous(deviceId).also { publishStatus(it) }
    }

    suspend fun seek(deviceId: String, positionSeconds: Int): Result<DeviceStatus> = callApi {
        api.seek(deviceId, SeekRequest(positionSeconds = positionSeconds.coerceAtLeast(0))).also {
            publishStatus(it)
        }
    }

    suspend fun setVolume(deviceId: String, volume: Int): Result<DeviceStatus> = callApi {
        api.setVolume(deviceId, VolumeRequest(volume = volume.coerceIn(0, 100))).also {
            publishStatus(it)
        }
    }

    suspend fun stepVolume(deviceId: String, delta: Int): Result<DeviceStatus> = callApi {
        api.setVolume(deviceId, VolumeRequest(delta = delta.coerceIn(-20, 20))).also {
            publishStatus(it)
        }
    }

    suspend fun setMute(deviceId: String, mute: Boolean): Result<DeviceStatus> = callApi {
        api.setMute(deviceId, MuteRequest(mute = mute)).also { publishStatus(it) }
    }

    suspend fun setMode(
        deviceId: String,
        shuffle: Boolean? = null,
        repeat: String? = null,
        crossfade: Boolean? = null,
    ): Result<DeviceStatus> = callApi {
        api.setMode(deviceId, ModeRequest(shuffle = shuffle, repeat = repeat, crossfade = crossfade)).also {
            publishStatus(it)
        }
    }

    suspend fun setSleepTimer(deviceId: String, seconds: Int?): Result<DeviceStatus> = callApi {
        api.setSleepTimer(deviceId, SleepTimerRequest(seconds = seconds)).also {
            publishStatus(it)
        }
    }

    // Queue
    suspend fun getQueue(deviceId: String, start: Int = 0, count: Int = 100): Result<QueueResponse> = callApi {
        api.getQueue(deviceId, start, count)
    }

    suspend fun addToQueue(deviceId: String, request: AddQueueRequest): Result<QueueMutationResponse> = callApi {
        api.addToQueue(deviceId, request)
    }

    suspend fun playQueueItem(deviceId: String, index: Int): Result<DeviceStatus> = callApi {
        api.playQueueItem(deviceId, QueuePlayRequest(index = index)).also { publishStatus(it) }
    }

    suspend fun reorderQueue(deviceId: String, fromIndex: Int, toIndex: Int): Result<QueueResponse> = callApi {
        api.reorderQueue(deviceId, QueueReorderRequest(fromIndex = fromIndex, toIndex = toIndex))
    }

    suspend fun removeQueueItem(deviceId: String, index: Int): Result<QueueResponse> = callApi {
        api.removeQueueItem(deviceId, index)
    }

    suspend fun clearQueue(deviceId: String): Result<OkResponse> = callApi {
        api.clearQueue(deviceId)
    }

    suspend fun saveQueue(deviceId: String, title: String): Result<SaveQueueResponse> = callApi {
        api.saveQueue(deviceId, SaveQueueRequest(title = title.trim()))
    }

    // Amazon Music Auth
    suspend fun getAmazonAuthStatus(): Result<AmazonAuthStatus> = callApi {
        api.getAmazonAuthStatus()
    }

    suspend fun beginAmazonAuth(): Result<AmazonAuthBeginResponse> = callApi {
        api.beginAmazonAuth()
    }

    suspend fun completeAmazonAuth(): Result<AmazonAuthStatus> = callApi {
        api.completeAmazonAuth()
    }

    suspend fun logoutAmazonAuth(): Result<OkResponse> = callApi {
        api.logoutAmazonAuth()
    }

    // Music Services, Search, Browse & Play
    suspend fun getMusicServices(): Result<MusicServicesResponse> = callApi {
        api.getMusicServices()
    }

    suspend fun searchMusic(
        query: String,
        category: String = "all",
        index: Int = 0,
        count: Int = 30,
        service: String = "amazon",
    ): Result<MusicListResponse> = callApi {
        api.searchMusic(query = query, category = category, index = index, count = count, service = service)
    }

    suspend fun browseMusic(
        itemId: String = "root",
        index: Int = 0,
        count: Int = 50,
        service: String = "amazon",
    ): Result<MusicListResponse> = callApi {
        api.browseMusic(itemId = itemId, index = index, count = count, service = service)
    }

    suspend fun playMusic(request: PlayMusicRequest): Result<PlayResult> = callApi {
        api.playMusic(request).also { result ->
            result.status?.let { publishStatus(it) }
        }
    }

    // Favorites & Recent
    suspend fun getFavorites(): Result<FavoritesResponse> = callApi { api.getFavorites() }

    suspend fun createFavorite(request: CreateFavoriteRequest): Result<FavoriteItem> = callApi {
        api.createFavorite(request)
    }

    suspend fun updateFavorite(favoriteId: String, request: UpdateFavoriteRequest): Result<FavoriteItem> = callApi {
        api.updateFavorite(favoriteId, request)
    }

    suspend fun deleteFavorite(favoriteId: String): Result<OkResponse> = callApi {
        api.deleteFavorite(favoriteId)
    }

    suspend fun playFavorite(deviceId: String, favoriteId: String, source: String): Result<PlayResult> = callApi {
        api.playFavorite(PlayFavoriteRequest(deviceId = deviceId, favoriteId = favoriteId, source = source))
            .also { result -> result.status?.let { publishStatus(it) } }
    }

    suspend fun getRecent(limit: Int = 20): Result<RecentPlaysResponse> = callApi {
        api.getRecent(limit)
    }

    // Radio
    suspend fun getRadioStations(): Result<RadioListResponse> = callApi { api.getRadioStations() }

    suspend fun createRadioStation(request: CreateRadioRequest): Result<RadioStation> = callApi {
        api.createRadioStation(request)
    }

    suspend fun updateRadioStation(stationId: String, request: UpdateRadioRequest): Result<RadioStation> = callApi {
        api.updateRadioStation(stationId, request)
    }

    suspend fun deleteRadioStation(stationId: String): Result<OkResponse> = callApi {
        api.deleteRadioStation(stationId)
    }

    suspend fun validateRadioStream(streamUrl: String): Result<ValidateRadioResponse> = callApi {
        api.validateRadioStream(ValidateRadioRequest(streamUrl = streamUrl.trim()))
    }

    suspend fun playRadio(
        deviceId: String,
        stationId: String? = null,
        streamUrl: String? = null,
        name: String? = null,
    ): Result<PlayResult> = callApi {
        api.playRadio(
            PlayRadioRequest(
                deviceId = deviceId,
                stationId = stationId,
                streamUrl = streamUrl,
                name = name,
            )
        ).also { result -> result.status?.let { publishStatus(it) } }
    }

    suspend fun importSonosRadio(): Result<ImportSonosRadioResponse> = callApi {
        api.importSonosRadio()
    }

    // Local Media
    suspend fun getLocalMedia(query: String = "", index: Int = 0, count: Int = 100): Result<LocalMediaResponse> = callApi {
        api.getLocalMedia(query = query, index = index, count = count)
    }

    suspend fun scanLocalMedia(): Result<LocalMediaScanResponse> = callApi {
        api.scanLocalMedia()
    }

    suspend fun playLocalMedia(deviceId: String, trackId: String, action: String = "play_now"): Result<PlayResult> = callApi {
        api.playLocalMedia(PlayLocalMediaRequest(deviceId = deviceId, trackId = trackId, action = action))
            .also { result -> result.status?.let { publishStatus(it) } }
    }

    fun asApiError(throwable: Throwable): SonosApiException = ApiErrorMapper.map(throwable)
}
