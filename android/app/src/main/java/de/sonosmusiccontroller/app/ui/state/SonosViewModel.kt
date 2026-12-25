package de.sonosmusiccontroller.app.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.model.AudioInputInfo
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalLibraryItem
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.NfcTagAction
import de.sonosmusiccontroller.app.data.model.RadioBrowserStation
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SavedPlaylist
import de.sonosmusiccontroller.app.data.model.SonosAlarm
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.data.model.SonosScene
import de.sonosmusiccontroller.app.data.security.ThemeMode
import de.sonosmusiccontroller.app.system.FavoriteShortcutManager
import de.sonosmusiccontroller.app.system.NfcSonosHelper
import de.sonosmusiccontroller.app.system.SonosQuickLaunchWidgetProvider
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
            amazonAuth = repository.getAmazonAuthStatus(),
            customFavorites = repository.getCustomFavorites(),
            radioStations = repository.getRadioStations(),
            recentPlays = repository.getRecent(),
            searchHistory = repository.getSearchHistory(),
            localPlaylists = repository.getLocalPlaylists(),
            scenes = repository.getScenes(),
            volumeLimits = repository.getVolumeLimits(),
            callPermissionGranted = app.callStateMonitor.hasPermission(),
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var positionTickerJob: Job? = null
    private var volumeHudJob: Job? = null
    private var searchJob: Job? = null

    init {
        observePreferences()
        observeRepositoryState()
        startPositionTicker()
        refreshAll(initial = true)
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

    private fun observeRepositoryState() {
        viewModelScope.launch {
            repository.pollingActive.collect { active ->
                _uiState.update { it.copy(pollingActive = active) }
            }
        }
        viewModelScope.launch {
            repository.activeStatus.collect { status ->
                if (status != null) {
                    _uiState.update { it.copy(activeStatus = status) }
                }
            }
        }
        viewModelScope.launch {
            repository.devices.collect { devs ->
                _uiState.update { state ->
                    val resolved = resolveSelectedDeviceId(state.selectedDeviceId, devs.map { d -> d.id })
                    state.copy(devices = devs, selectedDeviceId = resolved)
                }
            }
        }
        viewModelScope.launch {
            repository.groups.collect { grps ->
                _uiState.update { it.copy(groups = grps) }
            }
        }
        viewModelScope.launch {
            repository.volumeLimits.collect { limits ->
                _uiState.update { it.copy(volumeLimits = limits) }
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
        if (foreground && repository.hasAnyConfiguredSpeaker()) {
            repository.startPolling()
        }
    }

    fun refreshAll(initial: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                if (initial) it.copy(isInitializing = true) else it.copy(isRefreshing = true)
            }
            _uiState.update {
                it.copy(
                    amazonAuth = repository.getAmazonAuthStatus(),
                    customFavorites = repository.getCustomFavorites(),
                    radioStations = repository.getRadioStations(),
                    recentPlays = repository.getRecent(),
                    searchHistory = repository.getSearchHistory(),
                    localPlaylists = repository.getLocalPlaylists(),
                    scenes = repository.getScenes(),
                    volumeLimits = repository.getVolumeLimits(),
                    callPermissionGranted = app.callStateMonitor.hasPermission(),
                )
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
                if (response.devices.any { it.online }) {
                    repository.startPolling()
                    if (resolvedId.isNotBlank()) {
                        refreshStatus(resolvedId)
                        refreshQueue(resolvedId)
                        refreshSound(resolvedId)
                        refreshHardwareSettings(resolvedId)
                    }
                    refreshFavorites()
                    refreshSearchCategories()
                    refreshPlaylists()
                    refreshScenes()
                    checkLocalLibrary()
                    refreshAudioInputs()
                }
            }.onFailure { if (!initial) handleError(it) }

            _uiState.update { it.copy(isInitializing = false, isRefreshing = false) }
        }
    }

    fun selectDevice(deviceId: String) {
        if (deviceId.isBlank()) return
        repository.selectDevice(deviceId)
        _uiState.update {
            it.copy(
                selectedDeviceId = deviceId,
                soundSettings = null,
                hardwareSettings = null,
            )
        }
        refreshStatus(deviceId)
        refreshQueue(deviceId)
        refreshSound(deviceId)
        refreshHardwareSettings(deviceId)
    }

    fun refreshStatus(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.getDeviceStatus(deviceId)
                .onSuccess { status -> _uiState.update { it.copy(activeStatus = status) } }
                .onFailure { handleError(it, silent = true) }
        }
    }

    fun refreshSound(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.getSoundSettings(deviceId)
                .onSuccess { sound -> _uiState.update { it.copy(soundSettings = sound) } }
                .onFailure { /* optional capabilities */ }
        }
    }

    // Speaker Configuration & Discovery
    fun addSpeaker(ipAddress: String, customName: String?, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingSpeaker = true) }
            val result = repository.addSpeaker(ipAddress, customName)
            result.onSuccess { response ->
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
                repository.startPolling()
                showMessage("Sonos-Box gespeichert (${response.devices.size} im Haushalt gefunden).")
                if (resolved.isNotBlank()) {
                    refreshStatus(resolved)
                    refreshQueue(resolved)
                    refreshSound(resolved)
                    refreshFavorites()
                    refreshSearchCategories()
                }
                onDone(true)
            }.onFailure {
                handleError(it)
                onDone(false)
            }
            _uiState.update { it.copy(isSavingSpeaker = false) }
        }
    }

    fun updateSpeaker(oldIp: String, newIp: String, customName: String?, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingSpeaker = true) }
            repository.updateSpeaker(oldIp, newIp, customName)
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
                    showMessage("Lautsprecher aktualisiert.")
                    onDone(true)
                }
                .onFailure {
                    handleError(it)
                    onDone(false)
                }
            _uiState.update { it.copy(isSavingSpeaker = false) }
        }
    }

    fun removeSpeaker(ipOrUid: String) {
        viewModelScope.launch {
            repository.removeSpeaker(ipOrUid)
                .onSuccess { response ->
                    val resolved = resolveSelectedDeviceId(
                        _uiState.value.selectedDeviceId,
                        response.devices.map { it.id },
                    )
                    _uiState.update {
                        it.copy(
                            devices = response.devices,
                            groups = response.groups,
                            selectedDeviceId = resolved,
                            activeStatus = if (response.devices.isEmpty()) null else it.activeStatus,
                        )
                    }
                    if (response.devices.isEmpty()) repository.stopPolling()
                    showMessage("Lautsprecher entfernt.")
                }
                .onFailure { handleError(it) }
        }
    }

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
                    if (response.devices.any { it.online }) {
                        repository.startPolling()
                        if (resolved.isNotBlank()) {
                            refreshStatus(resolved)
                            refreshQueue(resolved)
                            refreshSound(resolved)
                            refreshFavorites()
                            refreshSearchCategories()
                        }
                    }
                    showMessage("${response.devices.size} Lautsprecher gefunden.")
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(isDiscovering = false) }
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
            _uiState.value.activeStatus?.mute
                ?: _uiState.value.devices.firstOrNull { it.id == deviceId }?.mute ?: false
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
                de.sonosmusiccontroller.app.data.model.UpdateSoundRequest(
                    bass = bass,
                    treble = treble,
                    loudness = loudness,
                    balance = balance,
                ),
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

    // Groups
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
                    val where = if (response.savedAs == "sonos_playlist") "auf Sonos" else "lokal"
                    showMessage("Playlist „${response.title}“ ($where) gespeichert.")
                    refreshPlaylists()
                }
                .onFailure { handleError(it) }
        }
    }

    fun loadMoreQueue() {
        val state = _uiState.value
        val deviceId = state.selectedDeviceId.ifBlank { repository.currentDeviceId() }
        if (deviceId.isBlank()) return
        if (state.queueLoading || state.queueLoadingMore) return
        if (state.queueItems.size >= state.queueTotal) return
        viewModelScope.launch {
            _uiState.update { it.copy(queueLoadingMore = true) }
            repository.getQueue(deviceId, start = state.queueItems.size, count = 100)
                .onSuccess { response ->
                    _uiState.update { current ->
                        val existingIndices = current.queueItems.mapTo(HashSet()) { it.index }
                        val appended = response.items.filter { it.index !in existingIndices }
                        current.copy(
                            queueItems = current.queueItems + appended,
                            queueTotal = response.total.coerceAtLeast(current.queueItems.size + appended.size),
                            queueLoadingMore = false,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(queueLoadingMore = false) }
                    handleError(error, silent = true)
                }
        }
    }

    fun updateQueueFilter(query: String) {
        _uiState.update { it.copy(queueFilterQuery = query) }
    }

    // Amazon Music SMAPI
    fun refreshAmazonAuth() {
        _uiState.update { it.copy(amazonAuth = repository.getAmazonAuthStatus()) }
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
                    showMessage(response.message)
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
                        refreshSearchCategories()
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
        repository.logoutAmazonAuth()
        _uiState.update {
            it.copy(
                amazonAuth = repository.getAmazonAuthStatus(),
                amazonLibraryItems = emptyList(),
            )
        }
        showMessage("Amazon Music wurde getrennt.")
    }

    fun dismissAmazonPrompt() {
        _uiState.update { it.copy(amazonAuthPromptVisible = false) }
    }

    fun consumePendingOpenUrl() {
        _uiState.update { it.copy(pendingOpenUrl = null) }
    }

    fun refreshSearchCategories() {
        viewModelScope.launch {
            val categories = runCatching { repository.getSearchCategories() }.getOrNull()
            if (!categories.isNullOrEmpty()) {
                _uiState.update { it.copy(searchCategories = categories) }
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
        val updatedHistory = repository.recordSearchQuery(query)
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    searchLoading = true,
                    searchLoadingMore = false,
                    searchError = null,
                    searchPerformed = true,
                    searchHistory = updatedHistory,
                )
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

    fun loadMoreSearchResults() {
        val state = _uiState.value
        val query = state.searchQuery.trim()
        if (query.isEmpty() || state.searchLoading || state.searchLoadingMore || !state.searchHasMore) return
        viewModelScope.launch {
            _uiState.update { it.copy(searchLoadingMore = true) }
            repository.searchMusic(
                query = query,
                category = state.selectedCategory,
                index = state.searchResults.size,
            )
                .onSuccess { response ->
                    _uiState.update { current ->
                        val existingIds = current.searchResults.mapTo(HashSet()) { it.id }
                        val appended = response.items.filter { it.id !in existingIds }
                        current.copy(
                            searchResults = current.searchResults + appended,
                            searchHasMore = response.hasMore && appended.isNotEmpty(),
                            searchLoadingMore = false,
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(searchLoadingMore = false) }
                    handleError(error)
                }
        }
    }

    fun selectSearchHistoryItem(query: String) {
        val cleaned = query.trim()
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(searchQuery = cleaned) }
        performSearch()
    }

    fun removeSearchHistoryItem(query: String) {
        val updated = repository.removeSearchQuery(query)
        _uiState.update { it.copy(searchHistory = updated) }
    }

    fun clearSearchHistory() {
        repository.clearSearchHistory()
        _uiState.update { it.copy(searchHistory = emptyList()) }
    }

    fun updateLibraryFilter(query: String) {
        _uiState.update { it.copy(libraryFilterQuery = query) }
    }

    fun loadAmazonLibraryRoot() {
        viewModelScope.launch {
            _uiState.update { it.copy(amazonLibraryLoading = true, amazonLibraryError = null) }
            repository.browseMusic(itemId = "root")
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
            itemType = item.itemType,
            canPlay = item.canPlay,
            isLoading = true,
        )
        _uiState.update { it.copy(browseStack = it.browseStack + newLevel) }
        viewModelScope.launch {
            repository.browseMusic(itemId = item.id)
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

    fun loadMoreBrowseLevel() {
        val top = _uiState.value.browseStack.lastOrNull() ?: return
        if (top.isLoading || top.isLoadingMore || !top.hasMore) return
        val targetId = top.itemId
        val startIndex = top.items.size
        _uiState.update { state ->
            state.copy(
                browseStack = state.browseStack.mapIndexed { idx, level ->
                    if (idx == state.browseStack.lastIndex && level.itemId == targetId) {
                        level.copy(isLoadingMore = true)
                    } else {
                        level
                    }
                },
            )
        }
        viewModelScope.launch {
            repository.browseMusic(itemId = targetId, index = startIndex)
                .onSuccess { response ->
                    _uiState.update { state ->
                        val updated = state.browseStack.map { level ->
                            if (level.itemId == targetId && level.isLoadingMore) {
                                val existingIds = level.items.mapTo(HashSet()) { it.id }
                                val appended = response.items.filter { it.id !in existingIds }
                                level.copy(
                                    items = level.items + appended,
                                    isLoadingMore = false,
                                    hasMore = response.hasMore && appended.isNotEmpty(),
                                )
                            } else {
                                level
                            }
                        }
                        state.copy(browseStack = updated)
                    }
                }
                .onFailure { error ->
                    _uiState.update { state ->
                        val updated = state.browseStack.map { level ->
                            if (level.itemId == targetId && level.isLoadingMore) {
                                level.copy(isLoadingMore = false)
                            } else {
                                level
                            }
                        }
                        state.copy(browseStack = updated)
                    }
                    handleError(error)
                }
        }
    }

    fun playMusicItem(
        item: MusicItem,
        action: String = "play_now",
        shuffle: Boolean = false,
        contextContainer: MusicItem? = null,
    ) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playMusic(deviceId, item, action, shuffle, contextContainer)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    val label = when (action) {
                        "play_next" -> "Als Nächstes eingereiht: ${item.title}"
                        "add_to_queue" -> "Zur Warteschlange hinzugefügt: ${item.title}"
                        else -> result.message
                    }
                    showMessage(label)
                    refreshQueue(deviceId)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    // Favorites & Recent
    fun refreshFavorites() {
        viewModelScope.launch {
            _uiState.update { it.copy(favoritesLoading = true) }
            val custom = repository.getCustomFavorites()
            val sonos = repository.getSonosFavorites().getOrElse {
                handleError(it, silent = true)
                _uiState.value.sonosFavorites
            }
            _uiState.update {
                it.copy(
                    sonosFavorites = sonos,
                    customFavorites = custom,
                    recentPlays = repository.getRecent(),
                    favoritesLoading = false,
                )
            }
            FavoriteShortcutManager.updateShortcuts(app, custom + sonos, _uiState.value.scenes)
            SonosQuickLaunchWidgetProvider.updateAll(app)
        }
    }

    fun playFavorite(favorite: FavoriteItem) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playFavorite(deviceId, favorite)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshQueue(deviceId)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun playFavoriteById(favoriteId: String, source: String) {
        val candidates = _uiState.value.allFavorites.ifEmpty { repository.getCustomFavorites() }
        val fav = candidates.firstOrNull {
            it.id == favoriteId && (source.isBlank() || it.source == source)
        } ?: candidates.firstOrNull { it.id == favoriteId }
            ?: return
        playFavorite(fav)
    }

    fun addMusicItemToFavorites(item: MusicItem, isQuickTile: Boolean = false) {
        repository.createCustomFavorite(
            title = item.title,
            subtitle = item.subtitle ?: item.artist,
            kind = "music_item",
            albumArtUrl = item.albumArtUrl,
            isQuickTile = isQuickTile,
            itemId = item.id,
            itemType = item.itemType,
            service = item.service,
        )
        showMessage("„${item.title}“ zu Favoriten hinzugefügt.")
        refreshFavorites()
    }

    fun createCustomFavorite(
        title: String,
        subtitle: String?,
        uri: String?,
        isQuickTile: Boolean,
    ) {
        repository.createCustomFavorite(
            title = title,
            subtitle = subtitle,
            kind = if (!uri.isNullOrBlank()) "radio" else "music_item",
            uri = uri,
            isQuickTile = isQuickTile,
        )
        showMessage("Favorit gespeichert.")
        refreshFavorites()
    }

    fun updateFavorite(favoriteId: String, title: String, subtitle: String?, isQuickTile: Boolean) {
        repository.updateCustomFavorite(favoriteId, title.trim(), subtitle?.trim()?.ifBlank { null }, isQuickTile)
        showMessage("Favorit aktualisiert.")
        refreshFavorites()
    }

    fun toggleFavoriteQuickTile(favorite: FavoriteItem) {
        if (favorite.source != "custom") {
            showMessage("Nur eigene Favoriten können als Kachel angepinnt werden.")
            return
        }
        repository.updateCustomFavorite(favorite.id, isQuickTile = !favorite.isQuickTile)
        refreshFavorites()
    }

    fun deleteFavorite(favoriteId: String) {
        repository.deleteCustomFavorite(favoriteId)
        showMessage("Favorit gelöscht.")
        refreshFavorites()
    }

    fun playRecentItem(item: RecentPlayItem) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            when {
                item.kind.equals("radio", ignoreCase = true) && !item.uri.isNullOrBlank() -> {
                    repository.playRadio(deviceId, item.uri, item.title)
                }
                !item.itemId.isNullOrBlank() && item.service.equals("amazon", ignoreCase = true) -> {
                    repository.playMusic(
                        deviceId,
                        MusicItem(
                            id = item.itemId,
                            itemType = item.itemType ?: "track",
                            title = item.title,
                            albumArtUrl = item.albumArtUrl,
                            service = "amazon",
                        ),
                    )
                }
                else -> {
                    showMessage("Dieser Eintrag kann nicht direkt erneut gestartet werden.")
                    return@launch
                }
            }
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshQueue(deviceId)
                }
                .onFailure { handleError(it) }
        }
    }

    // Radio
    fun refreshRadio() {
        _uiState.update { it.copy(radioStations = repository.getRadioStations()) }
    }

    fun validateRadioUrl(streamUrl: String) {
        if (streamUrl.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(radioValidating = true, radioValidationResult = null) }
            val result = repository.validateRadioStream(streamUrl)
            _uiState.update { it.copy(radioValidating = false, radioValidationResult = result) }
        }
    }

    fun clearRadioValidation() {
        _uiState.update { it.copy(radioValidationResult = null) }
    }

    fun createRadioStation(name: String, streamUrl: String, genre: String?, validate: Boolean = true) {
        viewModelScope.launch {
            repository.createRadioStation(name, streamUrl, genre, validate)
                .onSuccess { station ->
                    showMessage("Sender „${station.name}“ gespeichert.")
                    _uiState.update { it.copy(radioValidationResult = null, radioStations = repository.getRadioStations()) }
                    SonosQuickLaunchWidgetProvider.updateAll(app)
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteRadioStation(stationId: String) {
        repository.deleteRadioStation(stationId)
        _uiState.update { it.copy(radioStations = repository.getRadioStations()) }
        SonosQuickLaunchWidgetProvider.updateAll(app)
        showMessage("Radiosender entfernt.")
    }

    fun playRadioStation(station: RadioStation) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playRadio(deviceId, station.streamUrl, station.name, station.id)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage("Spielt Radio: ${station.name}")
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun playRadioStationById(stationId: String) {
        val stations = _uiState.value.radioStations.ifEmpty { repository.getRadioStations() }
        val station = stations.firstOrNull { it.id == stationId }
        if (station == null) {
            showMessage("Radiosender wurde nicht gefunden.")
            return
        }
        playRadioStation(station)
    }

    fun importSonosRadio() {
        viewModelScope.launch {
            _uiState.update { it.copy(radioLoading = true) }
            repository.importSonosRadio()
                .onSuccess { response ->
                    _uiState.update { it.copy(radioStations = response.stations) }
                    SonosQuickLaunchWidgetProvider.updateAll(app)
                    showMessage("${response.imported} Sender importiert (${response.skipped} übersprungen).")
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(radioLoading = false) }
        }
    }

    // Phase 1: Playlists, Player Comfort & Household Actions
    fun refreshPlaylists() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    playlistsLoading = true,
                    localPlaylists = repository.getLocalPlaylists(),
                )
            }
            val sonos = repository.getSonosPlaylists().getOrElse {
                handleError(it, silent = true)
                _uiState.value.sonosPlaylists
            }
            _uiState.update {
                it.copy(
                    sonosPlaylists = sonos,
                    localPlaylists = repository.getLocalPlaylists(),
                    playlistsLoading = false,
                )
            }
        }
    }

    fun openSonosPlaylist(playlist: SonosPlaylist) {
        _uiState.update {
            it.copy(
                selectedSonosPlaylist = playlist,
                selectedLocalPlaylist = null,
                selectedSonosPlaylistTracks = emptyList(),
                selectedSonosPlaylistTotal = 0,
                selectedSonosPlaylistLoading = true,
                selectedSonosPlaylistLoadingMore = false,
            )
        }
        viewModelScope.launch {
            repository.getSonosPlaylistTracks(playlist.id, start = 0, count = 100)
                .onSuccess { response ->
                    _uiState.update { state ->
                        if (state.selectedSonosPlaylist?.id != playlist.id) {
                            state
                        } else {
                            state.copy(
                                selectedSonosPlaylistTracks = response.items,
                                selectedSonosPlaylistTotal = response.total,
                                selectedSonosPlaylistLoading = false,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(selectedSonosPlaylistLoading = false) }
                    handleError(error)
                }
        }
    }

    fun loadMoreSonosPlaylistTracks() {
        val state = _uiState.value
        val playlist = state.selectedSonosPlaylist ?: return
        if (state.selectedSonosPlaylistLoading || state.selectedSonosPlaylistLoadingMore) return
        if (state.selectedSonosPlaylistTracks.size >= state.selectedSonosPlaylistTotal) return
        viewModelScope.launch {
            _uiState.update { it.copy(selectedSonosPlaylistLoadingMore = true) }
            repository.getSonosPlaylistTracks(
                objectId = playlist.id,
                start = state.selectedSonosPlaylistTracks.size,
                count = 100,
            )
                .onSuccess { response ->
                    _uiState.update { current ->
                        if (current.selectedSonosPlaylist?.id != playlist.id) {
                            current.copy(selectedSonosPlaylistLoadingMore = false)
                        } else {
                            val existingIndices = current.selectedSonosPlaylistTracks.mapTo(HashSet()) { it.index }
                            val appended = response.items.filter { it.index !in existingIndices }
                            current.copy(
                                selectedSonosPlaylistTracks = current.selectedSonosPlaylistTracks + appended,
                                selectedSonosPlaylistTotal = response.total.coerceAtLeast(
                                    current.selectedSonosPlaylistTracks.size + appended.size,
                                ),
                                selectedSonosPlaylistLoadingMore = false,
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(selectedSonosPlaylistLoadingMore = false) }
                    handleError(error)
                }
        }
    }

    fun openLocalPlaylist(playlist: SavedPlaylist) {
        _uiState.update {
            it.copy(
                selectedLocalPlaylist = playlist,
                selectedSonosPlaylist = null,
                selectedSonosPlaylistTracks = emptyList(),
                selectedSonosPlaylistTotal = 0,
                selectedSonosPlaylistLoading = false,
                selectedSonosPlaylistLoadingMore = false,
            )
        }
    }

    fun closePlaylistDetail() {
        _uiState.update {
            it.copy(
                selectedSonosPlaylist = null,
                selectedSonosPlaylistTracks = emptyList(),
                selectedSonosPlaylistTotal = 0,
                selectedSonosPlaylistLoading = false,
                selectedSonosPlaylistLoadingMore = false,
                selectedLocalPlaylist = null,
            )
        }
    }

    fun playSonosPlaylist(
        playlist: SonosPlaylist,
        action: String = "play_now",
        shuffle: Boolean = false,
    ) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playSonosPlaylist(deviceId, playlist, action, shuffle)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshQueue(deviceId)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun playLocalPlaylist(
        playlist: SavedPlaylist,
        action: String = "play_now",
        shuffle: Boolean = false,
    ) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playLocalPlaylist(deviceId, playlist, action, shuffle)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshQueue(deviceId)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteSonosPlaylist(objectId: String) {
        viewModelScope.launch {
            repository.deleteSonosPlaylist(objectId)
                .onSuccess {
                    if (_uiState.value.selectedSonosPlaylist?.id == objectId) {
                        closePlaylistDetail()
                    }
                    showMessage("Sonos-Playlist gelöscht.")
                    refreshPlaylists()
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteLocalPlaylist(playlistId: String) {
        repository.deleteLocalPlaylist(playlistId)
        if (_uiState.value.selectedLocalPlaylist?.id == playlistId) {
            closePlaylistDetail()
        }
        showMessage("Lokale Playlist gelöscht.")
        refreshPlaylists()
    }

    fun saveCurrentTrackToFavorites() {
        val status = _uiState.value.activeStatus
        if (status?.currentTrack == null) {
            showMessage("Aktuell wird kein Titel abgespielt.")
            return
        }
        val saved = repository.saveCurrentTrackAsFavorite(status)
        if (saved != null) {
            showMessage("„${saved.title}“ zu Favoriten hinzugefügt.")
            refreshFavorites()
        } else {
            showMessage("Titel ist bereits in den Favoriten oder nicht speicherbar.")
        }
    }

    fun setSleepTimerEndOfTrack() {
        val deviceId = requireDeviceId() ?: return
        val track = _uiState.value.activeStatus?.currentTrack
        val seconds = if (track != null) {
            computeEndOfTrackSleepSeconds(track.durationSeconds, track.positionSeconds)
        } else {
            null
        }
        if (seconds == null) {
            showMessage("Für Live-Streams ohne Laufzeit nicht verfügbar.")
            return
        }
        viewModelScope.launch {
            repository.setSleepTimer(deviceId, seconds)
                .onSuccess { status ->
                    _uiState.update { it.copy(activeStatus = status) }
                    showMessage("Sleep-Timer bis Titelende gesetzt.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun rampVolumeDown(targetVolume: Int = 0) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.rampToVolume(deviceId, targetVolume)
                .onSuccess {
                    showMessage("Lautstärke wird sanft abgesenkt.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun pauseAllSpeakers() {
        viewModelScope.launch {
            _uiState.update { it.copy(householdActionBusy = true) }
            repository.pauseAllSpeakers()
                .onSuccess { count ->
                    showMessage(
                        if (count > 0) "Alle Lautsprecher pausiert ($count)." else "Keine aktiven Lautsprecher gefunden.",
                    )
                    refreshStatus()
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(householdActionBusy = false) }
        }
    }

    fun startPartyMode() {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(householdActionBusy = true) }
            repository.startPartyMode(deviceId)
                .onSuccess {
                    showMessage("Party-Modus gestartet.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(householdActionBusy = false) }
        }
    }

    fun ungroupAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(householdActionBusy = true) }
            repository.ungroupAll()
                .onSuccess {
                    showMessage("Alle Gruppen aufgelöst.")
                    refreshDevices()
                }
                .onFailure { handleError(it) }
            _uiState.update { it.copy(householdActionBusy = false) }
        }
    }

    // Phase 2: Alarms, Hardware Settings, Volume Limits & Scenes
    fun setAlarmsSheetOpen(open: Boolean) {
        _uiState.update { it.copy(alarmsSheetOpen = open) }
        if (open) refreshAlarms()
    }

    fun refreshAlarms() {
        viewModelScope.launch {
            _uiState.update { it.copy(alarmsLoading = true) }
            repository.getAlarms()
                .onSuccess { list ->
                    _uiState.update { it.copy(alarms = list, alarmsLoading = false) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(alarmsLoading = false) }
                    handleError(error)
                }
        }
    }

    fun createAlarm(alarm: SonosAlarm) {
        viewModelScope.launch {
            _uiState.update { it.copy(alarmsLoading = true) }
            repository.createAlarm(alarm)
                .onSuccess { list ->
                    _uiState.update { it.copy(alarms = list, alarmsLoading = false) }
                    showMessage("Wecker erstellt.")
                }
                .onFailure { error ->
                    _uiState.update { it.copy(alarmsLoading = false) }
                    handleError(error)
                }
        }
    }

    fun updateAlarm(alarm: SonosAlarm) {
        viewModelScope.launch {
            _uiState.update { it.copy(alarmsLoading = true) }
            repository.updateAlarm(alarm)
                .onSuccess { list ->
                    _uiState.update { it.copy(alarms = list, alarmsLoading = false) }
                    showMessage("Wecker aktualisiert.")
                }
                .onFailure { error ->
                    _uiState.update { it.copy(alarmsLoading = false) }
                    handleError(error)
                }
        }
    }

    fun toggleAlarmEnabled(alarm: SonosAlarm) {
        val next = alarm.copy(enabled = !alarm.enabled)
        viewModelScope.launch {
            repository.updateAlarm(next)
                .onSuccess { list ->
                    _uiState.update { it.copy(alarms = list) }
                    showMessage(if (next.enabled) "Wecker aktiviert." else "Wecker deaktiviert.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteAlarm(alarmId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(alarmsLoading = true) }
            repository.deleteAlarm(alarmId)
                .onSuccess { list ->
                    _uiState.update { it.copy(alarms = list, alarmsLoading = false) }
                    showMessage("Wecker gelöscht.")
                }
                .onFailure { error ->
                    _uiState.update { it.copy(alarmsLoading = false) }
                    handleError(error)
                }
        }
    }

    fun refreshHardwareSettings(deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.getHardwareSettings(deviceId)
                .onSuccess { hw ->
                    _uiState.update { state ->
                        if (state.selectedDeviceId == deviceId) {
                            state.copy(hardwareSettings = hw)
                        } else {
                            state
                        }
                    }
                }
                .onFailure { /* optional capabilities */ }
        }
    }

    fun setLedState(enabled: Boolean, deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.setLedState(deviceId, enabled)
                .onSuccess { hw ->
                    _uiState.update { state ->
                        if (state.selectedDeviceId == deviceId) state.copy(hardwareSettings = hw) else state
                    }
                    showMessage(if (enabled) "Status-LED eingeschaltet." else "Status-LED ausgeschaltet.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun setButtonLockState(locked: Boolean, deviceId: String = _uiState.value.selectedDeviceId) {
        if (deviceId.isBlank()) return
        viewModelScope.launch {
            repository.setButtonLockState(deviceId, locked)
                .onSuccess { hw ->
                    _uiState.update { state ->
                        if (state.selectedDeviceId == deviceId) state.copy(hardwareSettings = hw) else state
                    }
                    showMessage(if (locked) "Tastensperre aktiviert." else "Tastensperre deaktiviert.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun setVolumeLimit(deviceId: String, maxVolume: Int?) {
        if (deviceId.isBlank()) return
        val updated = repository.setVolumeLimit(deviceId, maxVolume)
        _uiState.update { it.copy(volumeLimits = updated) }
        val limit = updated[deviceId]
        showMessage(
            if (limit != null) "Lautstärke-Limit auf $limit % gesetzt." else "Lautstärke-Limit entfernt.",
        )
    }

    fun refreshScenes() {
        val loaded = repository.getScenes()
        _uiState.update { it.copy(scenes = loaded) }
        FavoriteShortcutManager.updateShortcuts(app, _uiState.value.allFavorites, loaded)
    }

    fun saveScene(scene: SonosScene) {
        val updated = repository.saveScene(scene)
        _uiState.update { it.copy(scenes = updated) }
        FavoriteShortcutManager.updateShortcuts(app, _uiState.value.allFavorites, updated)
        showMessage("Szene „${scene.name}“ gespeichert.")
    }

    fun deleteScene(sceneId: String) {
        val updated = repository.deleteScene(sceneId)
        _uiState.update { it.copy(scenes = updated) }
        FavoriteShortcutManager.updateShortcuts(app, _uiState.value.allFavorites, updated)
        showMessage("Szene gelöscht.")
    }

    fun runScene(scene: SonosScene) {
        viewModelScope.launch {
            repository.runScene(scene)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshDevices()
                    val targetDevice = result.deviceId.ifBlank { _uiState.value.selectedDeviceId }
                    if (targetDevice.isNotBlank()) {
                        refreshQueue(targetDevice)
                    }
                }
                .onFailure { handleError(it) }
        }
    }

    fun runSceneById(sceneId: String) {
        val scenes = _uiState.value.scenes.ifEmpty { repository.getScenes() }
        val scene = scenes.firstOrNull { it.id == sceneId }
        if (scene == null) {
            showMessage("Szene wurde nicht gefunden.")
            return
        }
        runScene(scene)
    }

    // Phase 3: Radio Browser, Local Music Library & Audio Inputs
    fun setRadioBrowserSheetOpen(open: Boolean) {
        _uiState.update { it.copy(radioBrowserSheetOpen = open) }
        if (open && _uiState.value.radioBrowserResults.isEmpty() && !_uiState.value.radioBrowserLoading) {
            loadTopRadioBrowser()
        }
    }

    fun updateRadioBrowserQuery(query: String) {
        _uiState.update { it.copy(radioBrowserQuery = query) }
    }

    fun updateRadioBrowserCountry(countryCode: String) {
        _uiState.update { it.copy(radioBrowserCountry = countryCode) }
    }

    fun updateRadioBrowserTag(tag: String) {
        _uiState.update { it.copy(radioBrowserTag = tag) }
    }

    fun searchRadioBrowser() {
        val state = _uiState.value
        val query = state.radioBrowserQuery.trim()
        val country = state.radioBrowserCountry.trim().ifBlank { null }
        val tag = state.radioBrowserTag.trim().ifBlank { null }
        viewModelScope.launch {
            _uiState.update { it.copy(radioBrowserLoading = true, radioBrowserError = null) }
            repository.searchRadioBrowser(query = query, countryCode = country, tag = tag)
                .onSuccess { results ->
                    _uiState.update {
                        it.copy(
                            radioBrowserResults = results,
                            radioBrowserLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update {
                        it.copy(
                            radioBrowserLoading = false,
                            radioBrowserError = apiErr.message,
                        )
                    }
                }
        }
    }

    fun loadTopRadioBrowser() {
        val country = _uiState.value.radioBrowserCountry.trim().ifBlank { null }
        viewModelScope.launch {
            _uiState.update { it.copy(radioBrowserLoading = true, radioBrowserError = null) }
            repository.getTopRadioBrowserStations(countryCode = country)
                .onSuccess { results ->
                    _uiState.update {
                        it.copy(
                            radioBrowserResults = results,
                            radioBrowserLoading = false,
                        )
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update {
                        it.copy(
                            radioBrowserLoading = false,
                            radioBrowserError = apiErr.message,
                        )
                    }
                }
        }
    }

    fun previewRadioBrowserStation(station: RadioBrowserStation) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playRadio(deviceId, station.streamUrl, station.name)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage("Spielt Vorschau: ${station.name}")
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun saveRadioBrowserStation(station: RadioBrowserStation) {
        viewModelScope.launch {
            repository.saveRadioBrowserStation(station)
                .onSuccess { saved ->
                    _uiState.update { it.copy(radioStations = repository.getRadioStations()) }
                    SonosQuickLaunchWidgetProvider.updateAll(app)
                    showMessage("Sender „${saved.name}“ gespeichert.")
                }
                .onFailure { handleError(it) }
        }
    }

    fun checkLocalLibrary() {
        viewModelScope.launch {
            repository.hasLocalMusicLibrary()
                .onSuccess { available ->
                    _uiState.update { it.copy(hasLocalLibrary = available) }
                }
                .onFailure { /* silent check */ }
        }
    }

    fun openLocalLibraryRoot() {
        val rootLevel = LocalBrowseLevel(
            objectId = "A:",
            title = "Musikbibliothek",
            isLoading = true,
        )
        _uiState.update { it.copy(localLibraryStack = listOf(rootLevel)) }
        viewModelScope.launch {
            repository.browseLocalLibrary(objectId = "A:", start = 0, count = 100)
                .onSuccess { response ->
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == "A:" && level.isLoading) {
                                level.copy(
                                    items = response.items,
                                    total = response.total,
                                    isLoading = false,
                                )
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == "A:" && level.isLoading) {
                                level.copy(isLoading = false, error = apiErr.message)
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                }
        }
    }

    fun openLocalLibraryItem(item: LocalLibraryItem) {
        if (!item.isContainer) {
            playLocalLibraryItem(item)
            return
        }
        val nextLevel = LocalBrowseLevel(
            objectId = item.id,
            title = item.title,
            isLoading = true,
        )
        _uiState.update { it.copy(localLibraryStack = it.localLibraryStack + nextLevel) }
        viewModelScope.launch {
            repository.browseLocalLibrary(objectId = item.id, start = 0, count = 100)
                .onSuccess { response ->
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == item.id && level.isLoading) {
                                level.copy(
                                    items = response.items,
                                    total = response.total,
                                    isLoading = false,
                                )
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                }
                .onFailure { error ->
                    val apiErr = repository.asApiError(error)
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == item.id && level.isLoading) {
                                level.copy(isLoading = false, error = apiErr.message)
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                }
        }
    }

    fun loadMoreLocalLibrary() {
        val top = _uiState.value.localLibraryStack.lastOrNull() ?: return
        if (top.isLoading || top.isLoadingMore || top.items.size >= top.total) return
        val targetId = top.objectId
        val startIndex = top.items.size
        _uiState.update { state ->
            state.copy(
                localLibraryStack = state.localLibraryStack.mapIndexed { idx, level ->
                    if (idx == state.localLibraryStack.lastIndex && level.objectId == targetId) {
                        level.copy(isLoadingMore = true)
                    } else {
                        level
                    }
                },
            )
        }
        viewModelScope.launch {
            repository.browseLocalLibrary(objectId = targetId, start = startIndex, count = 100)
                .onSuccess { response ->
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == targetId && level.isLoadingMore) {
                                val existingIds = level.items.mapTo(HashSet()) { it.id }
                                val appended = response.items.filter { it.id !in existingIds }
                                level.copy(
                                    items = level.items + appended,
                                    total = response.total.coerceAtLeast(level.items.size + appended.size),
                                    isLoadingMore = false,
                                )
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                }
                .onFailure { error ->
                    _uiState.update { state ->
                        val updated = state.localLibraryStack.map { level ->
                            if (level.objectId == targetId && level.isLoadingMore) {
                                level.copy(isLoadingMore = false)
                            } else {
                                level
                            }
                        }
                        state.copy(localLibraryStack = updated)
                    }
                    handleError(error)
                }
        }
    }

    fun popLocalLibraryLevel() {
        _uiState.update { state ->
            if (state.localLibraryStack.isEmpty()) {
                state
            } else {
                state.copy(localLibraryStack = state.localLibraryStack.dropLast(1))
            }
        }
    }

    fun clearLocalLibraryStack() {
        _uiState.update { it.copy(localLibraryStack = emptyList()) }
    }

    fun playLocalLibraryItem(item: LocalLibraryItem, action: String = "play_now") {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playLocalLibraryItem(deviceId, item, action)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    refreshQueue(deviceId)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    fun refreshAudioInputs() {
        viewModelScope.launch {
            repository.getAudioInputs()
                .onSuccess { inputs ->
                    _uiState.update { it.copy(audioInputs = inputs) }
                }
                .onFailure { /* silent check */ }
        }
    }

    fun playAudioInput(input: AudioInputInfo) {
        val deviceId = requireDeviceId() ?: return
        viewModelScope.launch {
            repository.playAudioInput(deviceId, input)
                .onSuccess { result ->
                    result.status?.let { s -> _uiState.update { it.copy(activeStatus = s) } }
                    showMessage(result.message)
                    _uiState.update { it.copy(recentPlays = repository.getRecent()) }
                }
                .onFailure { handleError(it) }
        }
    }

    // Phase 4: NFC, Backup & Call Auto-Pause
    fun setNfcWriteDialogOpen(open: Boolean) {
        _uiState.update {
            it.copy(
                nfcWriteDialogOpen = open,
                nfcWritePendingAction = if (open) it.nfcWritePendingAction else null,
            )
        }
    }

    fun startNfcWrite(action: NfcTagAction) {
        _uiState.update {
            it.copy(
                nfcWritePendingAction = action,
                nfcWriteDialogOpen = true,
            )
        }
    }

    fun cancelNfcWrite() {
        _uiState.update {
            it.copy(
                nfcWritePendingAction = null,
                nfcWriteDialogOpen = false,
            )
        }
    }

    fun onNfcTagWritten(result: Result<Unit>) {
        _uiState.update {
            it.copy(
                nfcWritePendingAction = null,
                nfcWriteDialogOpen = false,
            )
        }
        result
            .onSuccess { showMessage("NFC-Tag erfolgreich beschrieben.") }
            .onFailure { error ->
                showMessage(error.message ?: "NFC-Tag konnte nicht beschrieben werden.")
            }
    }

    fun handleDeepLinkAction(action: NfcTagAction) {
        action.deviceId?.takeIf { it.isNotBlank() }?.let { selectDevice(it) }
        when (action.action) {
            NfcSonosHelper.ACTION_PLAY_FAVORITE -> {
                val targetId = action.targetId?.takeIf { it.isNotBlank() } ?: return
                playFavoriteById(targetId, action.targetSource.orEmpty())
            }
            NfcSonosHelper.ACTION_PLAY_RADIO -> {
                val targetId = action.targetId?.takeIf { it.isNotBlank() } ?: return
                playRadioStationById(targetId)
            }
            NfcSonosHelper.ACTION_RUN_SCENE -> {
                val targetId = action.targetId?.takeIf { it.isNotBlank() } ?: return
                runSceneById(targetId)
            }
            NfcSonosHelper.ACTION_PAUSE_ALL -> {
                pauseAllSpeakers()
            }
        }
    }

    fun exportBackupJson(): String = repository.exportBackupJson()

    fun onBackupFileLoaded(rawJson: String) {
        val parsed = app.backupManager.parseBackupJson(rawJson)
        parsed
            .onSuccess {
                _uiState.update { it.copy(pendingBackupImportJson = rawJson) }
            }
            .onFailure { error ->
                showMessage(error.message ?: "Ungültige Backup-Datei.")
            }
    }

    fun confirmBackupImport(merge: Boolean) {
        val raw = _uiState.value.pendingBackupImportJson ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(backupBusy = true, pendingBackupImportJson = null) }
            val result = repository.importBackupJson(raw, merge)
            result
                .onSuccess { summary ->
                    val customFavs = repository.getCustomFavorites()
                    val stations = repository.getRadioStations()
                    val localPls = repository.getLocalPlaylists()
                    val scenes = repository.getScenes()
                    val history = repository.getSearchHistory()
                    val limits = repository.getVolumeLimits()
                    _uiState.update {
                        it.copy(
                            customFavorites = customFavs,
                            radioStations = stations,
                            localPlaylists = localPls,
                            scenes = scenes,
                            searchHistory = history,
                            volumeLimits = limits,
                            backupBusy = false,
                        )
                    }
                    FavoriteShortcutManager.updateShortcuts(app, _uiState.value.allFavorites, scenes)
                    SonosQuickLaunchWidgetProvider.updateAll(app)
                    showMessage(
                        "Backup importiert: ${summary.speakers} Lautsprecher, ${summary.favorites} Favoriten, " +
                            "${summary.radioStations} Sender, ${summary.playlists} Playlists, ${summary.scenes} Szenen.",
                    )
                    refreshAll()
                }
                .onFailure { error ->
                    _uiState.update { it.copy(backupBusy = false) }
                    showMessage(error.message ?: "Backup konnte nicht importiert werden.")
                }
        }
    }

    fun dismissBackupImport() {
        _uiState.update { it.copy(pendingBackupImportJson = null) }
    }

    fun setAutoPauseOnCall(enabled: Boolean) {
        repository.updateAutoPauseOnCall(enabled)
    }

    fun setResumeAfterCall(enabled: Boolean) {
        repository.updateResumeAfterCall(enabled)
    }

    fun updateCallPermissionGranted(granted: Boolean) {
        _uiState.update { it.copy(callPermissionGranted = granted) }
    }

    fun showExternalMessage(message: String) {
        if (message.isNotBlank()) {
            showMessage(message)
        }
    }

    // Theme Settings
    fun setThemeMode(mode: ThemeMode) = repository.updateThemeMode(mode)
    fun setDynamicColor(enabled: Boolean) = repository.updateDynamicColor(enabled)
    fun setAmazonBannerDismissed(dismissed: Boolean) = repository.updateAmazonBannerDismissed(dismissed)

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
            showMessage("Bitte füge zuerst eine Sonos-Box per IP-Adresse hinzu.")
            return null
        }
        return id
    }

    private fun resolveSelectedDeviceId(current: String, availableIds: List<String>): String {
        if (current.isNotBlank() && current in availableIds) return current
        return availableIds.firstOrNull() ?: ""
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

    companion object {
        fun computeEndOfTrackSleepSeconds(durationSeconds: Int, positionSeconds: Int): Int? {
            if (durationSeconds <= 0) return null
            return (durationSeconds - positionSeconds.coerceAtLeast(0)).coerceAtLeast(5)
        }
    }
}
