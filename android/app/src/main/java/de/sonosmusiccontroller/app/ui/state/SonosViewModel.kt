package de.sonosmusiccontroller.app.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.api.SonosSocketEvent
import de.sonosmusiccontroller.app.data.model.CreateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.CreateRadioRequest
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalTrack
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.PlayMusicRequest
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.UpdateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.UpdateRadioRequest
import de.sonosmusiccontroller.app.data.model.UpdateSoundRequest
import de.sonosmusiccontroller.app.data.security.ThemeMode
import de.sonosmusiccontroller.app.system.FavoriteShortcutManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SonosViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SonosApp
    private val repository = app.repository

    private val _uiState = MutableStateFlow(
        MainUiState(
            preferences = repository.preferences.value,
            selectedDeviceId = repository.preferences.value.selectedDeviceId,
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var positionTickerJob: Job? = null
    private var volumeHudJob: Job? = null
    private var searchJob: Job? = null

    init {
        observePreferences()
        observeSocket()
        startPositionTicker()
        if (repository.preferences.value.apiToken.isNotBlank()) {
            refreshAll(initial = true)
        } else {
            _uiState.update { it.copy(isInitializing = false) }
            testConnection(silent = true)
        }
    }

    private fun observePreferences() {
        viewModelScope.launch {
            repository.preferences.collect { prefs ->
                _uiState.update {
                    it.copy(
                        preferences = prefs,
                        selectedDeviceId = prefs.selectedDeviceId.ifBlank { it.selectedDeviceId },
                    )
                }
            }
        }
    }

    private fun observeSocket() {
        viewModelScope.launch {
            repository.socketConnected.collect { connected ->
                _uiState.update { it.copy(socketConnected = connected) }
            }
        }
        viewModelScope.launch {
            repository.socketEvents.collect { event ->
                when (event) {
                    is SonosSocketEvent.StatusUpdate -> {
                        val activeId = _uiState.value.selectedDeviceId
                        if (activeId.isBlank() || event.deviceId == activeId) {
                            repository.publishStatus(event.status)
                            _uiState.update {
                                it.copy(
                                    activeStatus = event.status,
                                    soundSettings = event.status.sound ?: it.soundSettings,
                                )
                            }
                        }
                    }
                    is SonosSocketEvent.DevicesUpdate -> {
                        repository.publishDevices(event.payload.devices)
                        _uiState.update { state ->
                            val resolved = resolveSelectedDeviceId(state.selectedDeviceId, event.payload.devices.map { d -> d.id })
                            if (resolved != state.selectedDeviceId && resolved.isNotBlank()) {
                                repository.selectDevice(resolved)
                            }
                            state.copy(
                                devices = event.payload.devices,
                                groups = event.payload.groups,
                                selectedDeviceId = resolved,
                            )
                        }
                    }
                    is SonosSocketEvent.QueueUpdate -> {
                        if (event.deviceId == _uiState.value.selectedDeviceId) {
                            _uiState.update {
                                it.copy(queueItems = event.queue.items, queueTotal = event.queue.total)
                            }
                        }
                    }
                    is SonosSocketEvent.ConnectionChanged -> {
                        _uiState.update { it.copy(socketConnected = event.connected) }
                    }
                }
            }
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                _uiState.update { state ->
                    val status = state.activeStatus ?: return@update state
                    val track = status.currentTrack ?: return@update state
                    if (!status.isPlaying || track.durationSeconds <= 0) return@update state
                    val nextPos = (track.positionSeconds + 1).coerceAtMost(track.durationSeconds)
                    val nextRem = (track.durationSeconds - nextPos).coerceAtLeast(0)
                    state.copy(
                        activeStatus = status.copy(
                            currentTrack = track.copy(
                                positionSeconds = nextPos,
                                remainingSeconds = nextRem,
                            )
                        )
                    )
                }
            }
        }
    }

    fun onForegroundChanged(foreground: Boolean) {
        repository.setForeground(foreground)
        if (foreground && repository.preferences.value.apiToken.isNotBlank()) {
            repository.startEvents()
            val deviceId = _uiState.value.selectedDeviceId
            if (deviceId.isNotBlank()) {
                refreshStatus(deviceId)
            }
        }
    }

    fun refreshAll(initial: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                if (initial) it.copy(isInitializing = true) else it.copy(isRefreshing = true)
            }
            repository.startEvents()

            val healthResult = repository.getHealth()
            healthResult.onSuccess { health ->
                _uiState.update { it.copy(health = health, healthCheckError = null) }
            }

            if (repository.preferences.value.apiToken.isBlank()) {
                _uiState.update {
                    it.copy(
                        isInitializing = false,
                        isRefreshing = false,
                    )
                }
                return@launch
            }

            val devicesResult = repository.getDevices()
            devicesResult.onSuccess { response ->
                val resolvedId = resolveSelectedDeviceId(
                    _uiState.value.selectedDeviceId,
                    response.devices.map { it.id },
                )
                if (resolvedId.isNotBlank()) {
                    repository.selectDevice(resolvedId)
                }
                _uiState.update {
                    it.copy(
                        devices = response.devices,
                        groups = response.groups,
                        selectedDeviceId = resolvedId,
                    )
                }
                if (resolvedId.isNotBlank()) {
                    refreshStatus(resolvedId)
                    refreshQueue(resolvedId)
                    refreshSound(resolvedId)
                }
            }.onFailure { handleError(it) }

            refreshFavorites()
            refreshRecent()
            refreshRadio()
            refreshAmazonAuth()
            refreshMusicServices()
            refreshLocalMedia()

            _uiState.update { it.copy(isInitializing = false, isRefreshing = false) }
        }
    }

    fun selectDevice(deviceId: String) {
        if (deviceId.isBlank()) return
        repository.selectDevice(deviceId)
        _uiState.update { it.copy(selectedDeviceId = deviceId, soundSettings = null) }
        refreshStatus(deviceId)
        refreshQueue(deviceId)
        refreshSound(deviceId)
    }

    fun refreshStatus(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.getDeviceStatus(deviceId)
                .onSuccess { status ->
                    _uiState.update {
                        it.copy(
                            activeStatus = status,
                            soundSettings = status.sound ?: it.soundSettings,
                        )
                    }
                }
                .onFailure { handleError(it, silent = true) }
        }
    }

    fun refreshSound(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.getSoundSettings(deviceId)
                .onSuccess { sound -> _uiState.update { it.copy(soundSettings = sound) } }
                .onFailure { /* optional endpoint may return unsupported */ }
        }
    }

    // Playback actions
    fun togglePlayPause() {
        val deviceId = requireDeviceId() ?: return
        val currentlyPlaying = _uiState.value.activeStatus?.isPlaying == true
        viewModelScope.launch {
            val result = if (currentlyPlaying) repository.pause(deviceId) else repository.play(deviceId)
            result
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun stopPlayback() {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.stop(deviceId)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun skipNext() {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.next(deviceId)
                .onSuccess { status ->
                    _uiState.update { it.copy(activeStatus = status) }
                    refreshQueue(deviceId)
                }
                .onFailure { handleError(it) }
        }
    }

    fun skipPrevious() {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.previous(deviceId)
                .onSuccess { status ->
                    _uiState.update { it.copy(activeStatus = status) }
                    refreshQueue(deviceId)
                }
                .onFailure { handleError(it) }
        }
    }

    fun seekTo(positionSeconds: Int) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.seek(deviceId, positionSeconds)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun setVolume(volume: Int, deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        val clamped = volume.coerceIn(0, 100)
        // Optimistic update for responsive slider
        _uiState.update { state ->
            val updatedStatus = if (state.selectedDeviceId == deviceId) {
                state.activeStatus?.copy(volume = clamped)
            } else {
                state.activeStatus
            }
            val updatedDevices = state.devices.map { d ->
                if (d.id == deviceId) d.copy(volume = clamped) else d
            }
            state.copy(activeStatus = updatedStatus, devices = updatedDevices)
        }
        viewModelScope.launch {
            repository.setVolume(deviceId, clamped)
                .onSuccess { status ->
                    if (deviceId == _uiState.value.selectedDeviceId) {
                        _uiState.update { it.copy(activeStatus = status) }
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun stepVolume(delta: Int, showHud: Boolean = true) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.stepVolume(deviceId, delta)
                .onSuccess { status ->
                    _uiState.update { state ->
                        val updatedDevices = state.devices.map { d ->
                            if (d.id == deviceId) d.copy(volume = status.volume, mute = status.mute) else d
                        }
                        state.copy(activeStatus = status, devices = updatedDevices)
                    }
                    if (showHud) {
                        showVolumeHud("${status.roomName.ifBlank { "Sonos" }}: ${status.volume}%")
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun toggleMute(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        val currentMute = if (deviceId == _uiState.value.selectedDeviceId) {
            _uiState.value.activeStatus?.mute ?: _uiState.value.devices.firstOrNull { it.id == deviceId }?.mute ?: false
        } else {
            _uiState.value.devices.firstOrNull { it.id == deviceId }?.mute ?: false
        }
        viewModelScope.launch {
            repository.setMute(deviceId, !currentMute)
                .onSuccess { status ->
                    _uiState.update { state ->
                        val updatedDevices = state.devices.map { d ->
                            if (d.id == deviceId) d.copy(mute = status.mute) else d
                        }
                        state.copy(
                            activeStatus = if (deviceId == state.selectedDeviceId) status else state.activeStatus,
                            devices = updatedDevices,
                        )
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun toggleShuffle() {
        val deviceId = requireDeviceId() ?: return
        val current = _uiState.value.activeStatus?.shuffle ?: false
        viewModelScope.launch {
            repository.setMode(deviceId, shuffle = !current)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun cycleRepeat() {
        val deviceId = requireDeviceId() ?: return
        val nextRepeat = when (_uiState.value.activeStatus?.repeat?.uppercase()) {
            "OFF", null -> "ALL"
            "ALL" -> "ONE"
            else -> "OFF"
        }
        viewModelScope.launch {
            repository.setMode(deviceId, repeat = nextRepeat)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun toggleCrossfade() {
        val deviceId = requireDeviceId() ?: return
        val current = _uiState.value.activeStatus?.crossfade ?: false
        viewModelScope.launch {
            repository.setMode(deviceId, crossfade = !current)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it) }
        }
    }

    fun setSleepTimer(seconds: Int?) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.setSleepTimer(deviceId, seconds)
                .onSuccess { status ->
                    _uiState.update { it.copy(activeStatus = status) }
                    val msg = if (seconds == null || seconds <= 0) {
                        "Sleep-Timer deaktiviert."
                    } else {
                        "Sleep-Timer auf ${seconds / 60} Min. gesetzt."
                    }
                    showMessage(msg)
                }
                .onFailure { handleError(it) }
        }
    }

    // Sound EQ
    fun updateSound(
        deviceId: String = _uiState.value.selectedDeviceId,
        bass: Int? = null,
        treble: Int? = null,
        loudness: Boolean? = null,
        balance: Int? = null,
    ) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.updateSoundSettings(
                deviceId,
                UpdateSoundRequest(bass = bass, treble = treble, loudness = loudness, balance = balance),
            )
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            soundSettings = updated,
                            activeStatus = if (it.selectedDeviceId == deviceId) {
                                it.activeStatus?.copy(sound = updated)
                            } else {
                                it.activeStatus
                            },
                        )
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    // Devices & Groups
    fun discoverDevices() {
        viewModelScope.launch {
            _uiState.update { it.copy(isDiscovering = true) }
            repository.discoverDevices()
                .onSuccess { response ->
                    val resolved = resolveSelectedDeviceId(
                        _uiState.value.selectedDeviceId,
                        response.devices.map { it.id },
                    )
                    if (resolved.isNotBlank()) repository.selectDevice(resolved)
                    _uiState.update {
                        it.copy(
                            devices = response.devices,
                            groups = response.groups,
                            selectedDeviceId = resolved,
                        )
                    }
                    showMessage("${response.devices.size} Lautsprecher gefunden.")
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(isDiscovering = false) }
        }
    }

    fun addManualDevice(ip: String, roomName: String?) {
        viewModelScope.launch {
            repository.addManualDevice(ip, roomName)
                .onSuccess { device ->
                    showMessage("Lautsprecher „${device.name.ifBlank { device.ipAddress }}“ hinzugefügt.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
        }
    }

    fun removeManualDevice(deviceId: String) {
        viewModelScope.launch {
            repository.removeManualDevice(deviceId)
                .onSuccess {
                    showMessage("Manueller Lautsprecher entfernt.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
        }
    }

    fun refreshDevices() {
        viewModelScope.launch {
            repository.getDevices()
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            devices = response.devices,
                            groups = response.groups,
                            selectedDeviceId = resolveSelectedDeviceId(
                                it.selectedDeviceId,
                                response.devices.map { d -> d.id },
                            ),
                        )
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun createGroup(coordinatorId: String, memberIds: List<String>) {
        viewModelScope.launch {
            repository.createGroup(coordinatorId, memberIds)
                .onSuccess {
                    showMessage("Gruppe wurde aktualisiert.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
        }
    }

    fun removeGroupMember(coordinatorId: String, deviceId: String) {
        viewModelScope.launch {
            repository.removeGroupMember(coordinatorId, deviceId)
                .onSuccess {
                    showMessage("Lautsprecher aus Gruppe entfernt.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
        }
    }

    fun setGroupVolume(coordinatorId: String, volume: Int) {
        viewModelScope.launch {
            repository.setGroupVolume(coordinatorId, volume)
                .onSuccess { refreshDevices() }
                .onFailure { handleError(it) }
        }
    }

    fun setGroupMute(coordinatorId: String, mute: Boolean) {
        viewModelScope.launch {
            repository.setGroupMute(coordinatorId, mute)
                .onSuccess { refreshDevices() }
                .onFailure { handleError(it) }
        }
    }

    // Queue
    fun refreshQueue(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(queueLoading = true) }
            repository.getQueue(deviceId)
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(queueItems = response.items, queueTotal = response.total)
                    }
                }
                .onFailure { handleError(it, silent = true) }
            _uiState.update { it.copy(queueLoading = false) }
        }
    }

    fun playQueueItem(index: Int) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playQueueItem(deviceId, index)
                .onSuccess { status ->
                    _uiState.update { it.copy(activeStatus = status) }
                    refreshQueue(deviceId)
                }
                .onFailure { handleError(it) }
        }
    }

    fun removeQueueItem(index: Int) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.removeQueueItem(deviceId, index)
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(queueItems = response.items, queueTotal = response.total)
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        val deviceId = requireDeviceId() ?: return
        if (fromIndex == toIndex) return
        // Optimistic swap for smooth drag UX
        _uiState.update { state ->
            val mutable = state.queueItems.toMutableList()
            if (fromIndex in mutable.indices && toIndex in mutable.indices) {
                val moved = mutable.removeAt(fromIndex)
                mutable.add(toIndex, moved)
                val reindexed = mutable.mapIndexed { idx, item -> item.copy(index = idx) }
                state.copy(queueItems = reindexed)
            } else {
                state
            }
        }
        viewModelScope.launch {
            repository.reorderQueue(deviceId, fromIndex, toIndex)
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(queueItems = response.items, queueTotal = response.total)
                    }
                }
                .onFailure {
                    handleError(it)
                    refreshQueue(deviceId)
                }
        }
    }

    fun clearQueue() {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.clearQueue(deviceId)
                .onSuccess {
                    _uiState.update { it.copy(queueItems = emptyList(), queueTotal = 0) }
                    showMessage("Warteschlange geleert.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun saveQueue(title: String) {
        val deviceId = requireDeviceId() ?: return
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.saveQueue(deviceId, title)
                .onSuccess { response ->
                    showMessage("Als Playlist „${response.title}“ gespeichert.")
                    refreshFavorites()
                }
                .onFailure { handleError(it) }
        }
    }

    // Amazon Auth
    fun refreshAmazonAuth() {
        viewModelScope.launch {
            repository.getAmazonAuthStatus()
                .onSuccess { status -> _uiState.update { it.copy(amazonAuth = status) } }
                .onFailure { /* silent if unconfigured */ }
        }
    }

    fun beginAmazonAuth() {
        viewModelScope.launch {
            _uiState.update { it.copy(amazonAuthBusy = true) }
            repository.beginAmazonAuth()
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            amazonAuth = it.amazonAuth.copy(
                                pending = true,
                                regUrl = response.regUrl,
                                linkCode = response.linkCode,
                                message = response.message,
                            ),
                            pendingOpenUrl = response.regUrl,
                            amazonAuthPromptVisible = false,
                        )
                    }
                    showMessage(response.message.ifBlank { "Amazon-Anmeldung im Browser geöffnet." })
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(amazonAuthBusy = false) }
        }
    }

    fun completeAmazonAuth() {
        viewModelScope.launch {
            _uiState.update { it.copy(amazonAuthBusy = true) }
            repository.completeAmazonAuth()
                .onSuccess { status ->
                    _uiState.update { it.copy(amazonAuth = status, amazonAuthPromptVisible = false) }
                    if (status.authenticated) {
                        showMessage("Amazon Music erfolgreich verknüpft!")
                        refreshMusicServices()
                        loadAmazonLibraryRoot()
                    } else {
                        showMessage(status.message ?: "Verknüpfung noch nicht abgeschlossen.")
                    }
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(amazonAuthBusy = false) }
        }
    }

    fun logoutAmazonAuth() {
        viewModelScope.launch {
            _uiState.update { it.copy(amazonAuthBusy = true) }
            repository.logoutAmazonAuth()
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            amazonAuth = it.amazonAuth.copy(authenticated = false, pending = false, regUrl = null, linkCode = null),
                            amazonLibraryItems = emptyList(),
                        )
                    }
                    showMessage("Amazon Music wurde getrennt.")
                    refreshMusicServices()
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(amazonAuthBusy = false) }
        }
    }

    fun dismissAmazonPrompt() {
        _uiState.update { it.copy(amazonAuthPromptVisible = false) }
    }

    fun consumePendingOpenUrl() {
        _uiState.update { it.copy(pendingOpenUrl = null) }
    }

    // Music Services, Search & Browse
    fun refreshMusicServices() {
        viewModelScope.launch {
            repository.getMusicServices()
                .onSuccess { response ->
                    val amazon = response.services.firstOrNull { it.serviceId.equals("amazon", ignoreCase = true) }
                        ?: response.services.firstOrNull()
                    val categories = amazon?.searchCategories
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { list -> if ("all" in list) list else listOf("all") + list }
                        ?: MainUiState.DEFAULT_SEARCH_CATEGORIES
                    _uiState.update {
                        it.copy(
                            musicServices = response.services,
                            searchCategories = categories,
                        )
                    }
                }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectSearchCategory(category: String) {
        _uiState.update { it.copy(selectedCategory = category) }
        if (_uiState.value.searchQuery.isNotBlank()) {
            performSearch()
        }
    }

    fun performSearch() {
        val query = _uiState.value.searchQuery.trim()
        if (query.isEmpty()) return
        val category = _uiState.value.selectedCategory
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(searchLoading = true, searchError = null, searchPerformed = true)
            }
            repository.searchMusic(query = query, category = category)
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            searchResults = response.items,
                            searchHasMore = response.hasMore,
                            searchLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update {
                        it.copy(
                            searchLoading = false,
                            searchError = apiErr.message,
                            amazonAuthPromptVisible = apiErr.isAmazonAuthRequired || it.amazonAuthPromptVisible,
                        )
                    }
                }
        }
    }

    fun loadAmazonLibraryRoot() {
        viewModelScope.launch {
            _uiState.update { it.copy(amazonLibraryLoading = true, amazonLibraryError = null) }
            repository.browseMusic(itemId = "root", service = "amazon")
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            amazonLibraryItems = response.items,
                            amazonLibraryLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update {
                        it.copy(
                            amazonLibraryLoading = false,
                            amazonLibraryError = apiErr.message,
                            amazonAuthPromptVisible = apiErr.isAmazonAuthRequired || it.amazonAuthPromptVisible,
                        )
                    }
                }
        }
    }

    fun openBrowseItem(item: MusicItem) {
        val newLevel = BrowseLevel(
            itemId = item.id,
            title = item.title,
            service = item.service,
            isLoading = true,
        )
        _uiState.update { it.copy(browseStack = it.browseStack + newLevel) }
        viewModelScope.launch {
            repository.browseMusic(itemId = item.id, service = item.service)
                .onSuccess { response ->
                    _uiState.update { state ->
                        val updated = state.browseStack.map { level ->
                            if (level.itemId == item.id && level.isLoading) {
                                level.copy(
                                    items = response.items,
                                    isLoading = false,
                                    hasMore = response.hasMore,
                                )
                            } else {
                                level
                            }
                        }
                        state.copy(browseStack = updated)
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update { state ->
                        val updated = state.browseStack.map { level ->
                            if (level.itemId == item.id && level.isLoading) {
                                level.copy(isLoading = false, error = apiErr.message)
                            } else {
                                level
                            }
                        }
                        state.copy(
                            browseStack = updated,
                            amazonAuthPromptVisible = apiErr.isAmazonAuthRequired || state.amazonAuthPromptVisible,
                        )
                    }
                }
        }
    }

    fun popBrowseLevel() {
        _uiState.update { state ->
            if (state.browseStack.isEmpty()) state else state.copy(browseStack = state.browseStack.dropLast(1))
        }
    }

    fun clearBrowseStack() {
        _uiState.update { it.copy(browseStack = emptyList()) }
    }

    fun playMusicItem(item: MusicItem, action: String = "play_now", shuffle: Boolean = false) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playMusic(
                PlayMusicRequest(
                    deviceId = deviceId,
                    service = item.service,
                    itemId = item.id,
                    itemType = item.itemType,
                    title = item.title,
                    artist = item.artist,
                    album = item.album,
                    albumArtUrl = item.albumArtUrl,
                    action = action,
                    shuffle = shuffle,
                )
            )
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    val label = when (action) {
                        "play_next" -> "Als Nächstes eingereiht: ${item.title}"
                        "add_to_queue" -> "Zur Warteschlange hinzugefügt: ${item.title}"
                        else -> result.message.ifBlank { "Spielt jetzt: ${item.title}" }
                    }
                    showMessage(label)
                    refreshQueue(deviceId)
                    refreshRecent()
                }
                .onFailure { handleError(it) }
        }
    }

    // Favorites & Recent
    fun refreshFavorites() {
        viewModelScope.launch {
            _uiState.update { it.copy(favoritesLoading = true) }
            repository.getFavorites()
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            sonosFavorites = response.sonosFavorites,
                            customFavorites = response.customFavorites,
                        )
                    }
                    FavoriteShortcutManager.updateShortcuts(
                        app,
                        response.customFavorites + response.sonosFavorites,
                    )
                }
                .onFailure { handleError(it, silent = true) }
            _uiState.update { it.copy(favoritesLoading = false) }
        }
    }

    fun refreshRecent() {
        viewModelScope.launch {
            repository.getRecent()
                .onSuccess { response -> _uiState.update { it.copy(recentPlays = response.items) } }
        }
    }

    fun playFavorite(favorite: FavoriteItem) {
        playFavoriteById(favorite.id, favorite.source, favorite.title)
    }

    fun playFavoriteById(favoriteId: String, source: String, label: String = "Favorit") {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playFavorite(deviceId, favoriteId, source)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message.ifBlank { "Starte: $label" })
                    refreshQueue(deviceId)
                    refreshRecent()
                }
                .onFailure { handleError(it) }
        }
    }

    fun addMusicItemToFavorites(item: MusicItem, isQuickTile: Boolean = false) {
        viewModelScope.launch {
            repository.createFavorite(
                CreateFavoriteRequest(
                    title = item.title,
                    subtitle = item.subtitle ?: item.artist,
                    kind = "music_item",
                    albumArtUrl = item.albumArtUrl,
                    isQuickTile = isQuickTile,
                    itemId = item.id,
                    itemType = item.itemType,
                    service = item.service,
                )
            )
                .onSuccess {
                    showMessage("„${item.title}“ zu Favoriten hinzugefügt.")
                    refreshFavorites()
                }
                .onFailure { handleError(it) }
        }
    }

    fun createCustomFavorite(
        title: String,
        subtitle: String?,
        uri: String?,
        isQuickTile: Boolean,
    ) {
        viewModelScope.launch {
            repository.createFavorite(
                CreateFavoriteRequest(
                    title = title.trim(),
                    subtitle = subtitle?.trim()?.ifBlank { null },
                    kind = if (!uri.isNullOrBlank()) "radio" else "music_item",
                    uri = uri?.trim()?.ifBlank { null },
                    isQuickTile = isQuickTile,
                )
            )
                .onSuccess {
                    showMessage("Favorit gespeichert.")
                    refreshFavorites()
                }
                .onFailure { handleError(it) }
        }
    }

    fun updateFavorite(favoriteId: String, title: String, subtitle: String?, isQuickTile: Boolean) {
        viewModelScope.launch {
            repository.updateFavorite(
                favoriteId,
                UpdateFavoriteRequest(
                    title = title.trim(),
                    subtitle = subtitle?.trim()?.ifBlank { null },
                    isQuickTile = isQuickTile,
                ),
            )
                .onSuccess {
                    showMessage("Favorit aktualisiert.")
                    refreshFavorites()
                }
                .onFailure { handleError(it) }
        }
    }

    fun toggleFavoriteQuickTile(favorite: FavoriteItem) {
        if (favorite.source != "custom") {
            showMessage("Nur eigene Favoriten können als Kachel angepinnt werden.")
            return
        }
        viewModelScope.launch {
            repository.updateFavorite(
                favorite.id,
                UpdateFavoriteRequest(isQuickTile = !favorite.isQuickTile),
            )
                .onSuccess { refreshFavorites() }
                .onFailure { handleError(it) }
        }
    }

    fun deleteFavorite(favoriteId: String) {
        viewModelScope.launch {
            repository.deleteFavorite(favoriteId)
                .onSuccess {
                    showMessage("Favorit gelöscht.")
                    refreshFavorites()
                }
                .onFailure { handleError(it) }
        }
    }

    fun playRecentItem(item: RecentPlayItem) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            when {
                item.kind.equals("radio", ignoreCase = true) && !item.uri.isNullOrBlank() -> {
                    repository.playRadio(deviceId, streamUrl = item.uri, name = item.title)
                }
                !item.itemId.isNullOrBlank() && !item.service.isNullOrBlank() -> {
                    repository.playMusic(
                        PlayMusicRequest(
                            deviceId = deviceId,
                            service = item.service,
                            itemId = item.itemId,
                            itemType = item.itemType ?: "track",
                            title = item.title,
                            albumArtUrl = item.albumArtUrl,
                            action = "play_now",
                        )
                    )
                }
                else -> {
                    showMessage("Dieser Eintrag kann nicht direkt erneut gestartet werden.")
                    return@launch
                }
            }
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message.ifBlank { "Spielt: ${item.title}" })
                    refreshQueue(deviceId)
                }
                .onFailure { handleError(it) }
        }
    }

    // Radio
    fun refreshRadio() {
        viewModelScope.launch {
            _uiState.update { it.copy(radioLoading = true) }
            repository.getRadioStations()
                .onSuccess { response -> _uiState.update { it.copy(radioStations = response.stations) } }
                .onFailure { handleError(it, silent = true) }
            _uiState.update { it.copy(radioLoading = false) }
        }
    }

    fun validateRadioUrl(streamUrl: String) {
        if (streamUrl.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(radioValidating = true, radioValidationResult = null) }
            repository.validateRadioStream(streamUrl)
                .onSuccess { result -> _uiState.update { it.copy(radioValidationResult = result) } }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(radioValidating = false) }
        }
    }

    fun clearRadioValidation() {
        _uiState.update { it.copy(radioValidationResult = null) }
    }

    fun createRadioStation(name: String, streamUrl: String, genre: String?, validate: Boolean = true) {
        viewModelScope.launch {
            repository.createRadioStation(
                CreateRadioRequest(
                    name = name.trim(),
                    streamUrl = streamUrl.trim(),
                    genre = genre?.trim()?.ifBlank { null },
                    validateStream = validate,
                )
            )
                .onSuccess { station ->
                    showMessage("Sender „${station.name}“ gespeichert.")
                    _uiState.update { it.copy(radioValidationResult = null) }
                    refreshRadio()
                }
                .onFailure { handleError(it) }
        }
    }

    fun updateRadioStation(stationId: String, name: String, streamUrl: String, genre: String?) {
        viewModelScope.launch {
            repository.updateRadioStation(
                stationId,
                UpdateRadioRequest(
                    name = name.trim(),
                    streamUrl = streamUrl.trim(),
                    genre = genre?.trim()?.ifBlank { null },
                ),
            )
                .onSuccess {
                    showMessage("Radiosender aktualisiert.")
                    refreshRadio()
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteRadioStation(stationId: String) {
        viewModelScope.launch {
            repository.deleteRadioStation(stationId)
                .onSuccess {
                    showMessage("Radiosender entfernt.")
                    refreshRadio()
                }
                .onFailure { handleError(it) }
        }
    }

    fun playRadioStation(station: RadioStation) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playRadio(
                deviceId = deviceId,
                stationId = station.id,
                streamUrl = station.streamUrl,
                name = station.name,
            )
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage("Spielt Radio: ${station.name}")
                    refreshRecent()
                }
                .onFailure { handleError(it) }
        }
    }

    fun importSonosRadio() {
        viewModelScope.launch {
            _uiState.update { it.copy(radioLoading = true) }
            repository.importSonosRadio()
                .onSuccess { response ->
                    _uiState.update { it.copy(radioStations = response.stations) }
                    showMessage("${response.imported} Sender importiert (${response.skipped} übersprungen).")
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(radioLoading = false) }
        }
    }

    // Local Media
    fun refreshLocalMedia(query: String = _uiState.value.localQuery) {
        viewModelScope.launch {
            _uiState.update { it.copy(localLoading = true, localQuery = query) }
            repository.getLocalMedia(query = query)
                .onSuccess { response ->
                    _uiState.update {
                        it.copy(
                            localMediaEnabled = response.enabled,
                            localMediaDir = response.mediaDir,
                            localTracks = response.tracks,
                            localTotal = response.total,
                        )
                    }
                }
                .onFailure { handleError(it, silent = true) }
            _uiState.update { it.copy(localLoading = false) }
        }
    }

    fun scanLocalMedia() {
        viewModelScope.launch {
            _uiState.update { it.copy(localScanning = true) }
            repository.scanLocalMedia()
                .onSuccess { response ->
                    showMessage("${response.tracks} lokale Titel erkannt (${response.scanned} Dateien geprüft).")
                    refreshLocalMedia()
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(localScanning = false) }
        }
    }

    fun playLocalTrack(track: LocalTrack, action: String = "play_now") {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playLocalMedia(deviceId, track.id, action)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    val msg = when (action) {
                        "play_next" -> "Als Nächstes: ${track.title}"
                        "add_to_queue" -> "Eingereiht: ${track.title}"
                        else -> "Spielt: ${track.title}"
                    }
                    showMessage(msg)
                    refreshQueue(deviceId)
                    refreshRecent()
                }
                .onFailure { handleError(it) }
        }
    }

    // Settings
    fun saveConnectionSettings(url: String, token: String) {
        repository.saveConnection(url, token)
        testConnection(silent = false)
        if (token.trim().isNotEmpty()) {
            refreshAll()
        }
    }

    fun testConnection(silent: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(healthCheckInProgress = true, healthCheckError = null) }
            repository.getHealth()
                .onSuccess { health ->
                    _uiState.update {
                        it.copy(
                            health = health,
                            healthCheckInProgress = false,
                            healthCheckError = null,
                        )
                    }
                    if (!silent) {
                        showMessage("Verbindung erfolgreich (Backend v${health.version.ifBlank { "?" }}).")
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update {
                        it.copy(
                            healthCheckInProgress = false,
                            healthCheckError = apiErr.message,
                        )
                    }
                    if (!silent) showMessage(apiErr.message)
                }
        }
    }

    fun setThemeMode(mode: ThemeMode) = repository.updateThemeMode(mode)
    fun setDynamicColor(enabled: Boolean) = repository.updateDynamicColor(enabled)

    // Sheet toggles
    fun setNowPlayingOpen(open: Boolean) {
        _uiState.update { it.copy(nowPlayingOpen = open) }
    }

    fun setSoundSheetOpen(open: Boolean) {
        if (open) refreshSound()
        _uiState.update { it.copy(soundSheetOpen = open) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun requireDeviceId(): String? {
        val id = _uiState.value.selectedDeviceId.ifBlank { repository.currentDeviceId() }
        if (id.isBlank()) {
            showMessage("Bitte wähle zuerst einen Sonos-Lautsprecher aus.")
            return null
        }
        return id
    }

    private fun resolveSelectedDeviceId(current: String, availableIds: List<String>): String {
        if (current.isNotBlank() && current in availableIds) return current
        return availableIds.firstOrNull() ?: current
    }

    private fun handleError(throwable: Throwable, silent: Boolean = false) {
        val error: SonosApiException = repository.asApiError(throwable)
        if (error.isAmazonAuthRequired) {
            _uiState.update { it.copy(amazonAuthPromptVisible = true) }
        }
        if (!silent) {
            showMessage(error.message)
        }
    }

    private fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun showVolumeHud(text: String) {
        volumeHudJob?.cancel()
        _uiState.update { it.copy(volumeHudText = text) }
        volumeHudJob = viewModelScope.launch {
            delay(1_800L)
            _uiState.update { it.copy(volumeHudText = null) }
        }
    }

    override fun onCleared() {
        positionTickerJob?.cancel()
        volumeHudJob?.cancel()
        searchJob?.cancel()
        super.onCleared()
    }
}
