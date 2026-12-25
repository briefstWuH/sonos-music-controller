package de.sonosmusiccontroller.app.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.sonosmusiccontroller.app.SonosApp
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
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
            amazonAuth = repository.getAmazonAuthStatus(),
            customFavorites = repository.getCustomFavorites(),
            radioStations = repository.getRadioStations(),
            recentPlays = repository.getRecent(),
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
                    }
                    refreshFavorites()
                    refreshSearchCategories()
                }
            }.onFailure { if (!initial) handleError(it) }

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
                }
                .onFailure { handleError(it) }
        }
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
            FavoriteShortcutManager.updateShortcuts(app, custom + sonos)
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
        val fav = _uiState.value.allFavorites.firstOrNull {
            it.id == favoriteId && (source.isBlank() || it.source == source)
        } ?: return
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
                }
                .onFailure { handleError(it) }
        }
    }

    fun deleteRadioStation(stationId: String) {
        repository.deleteRadioStation(stationId)
        _uiState.update { it.copy(radioStations = repository.getRadioStations()) }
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
}
