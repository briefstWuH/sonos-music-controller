package de.sonosmusiccontroller.app.data.repository

import de.sonosmusiccontroller.app.data.api.ApiErrorMapper
import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.direct.AmazonSmapiClient
import de.sonosmusiccontroller.app.data.direct.DirectLocalStore
import de.sonosmusiccontroller.app.data.direct.DirectPollingManager
import de.sonosmusiccontroller.app.data.direct.SonosSoapClient
import de.sonosmusiccontroller.app.data.direct.SonosXmlUtils
import de.sonosmusiccontroller.app.data.direct.SpeakerDescription
import de.sonosmusiccontroller.app.data.direct.SsdpDiscovery
import de.sonosmusiccontroller.app.data.direct.ZoneGroupInfo
import de.sonosmusiccontroller.app.data.model.AmazonAuthBeginResponse
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.ConfiguredSpeaker
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceListResponse
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.ImportSonosRadioResponse
import de.sonosmusiccontroller.app.data.model.MusicItem
import de.sonosmusiccontroller.app.data.model.MusicListResponse
import de.sonosmusiccontroller.app.data.model.PlayResult
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.QueueResponse
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlayItem
import de.sonosmusiccontroller.app.data.model.SaveQueueResponse
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.model.UpdateSoundRequest
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.data.security.AppPreferences
import de.sonosmusiccontroller.app.data.security.SecureCredentialStore
import de.sonosmusiccontroller.app.data.security.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 100% eigenstaendiges Direct-Repository: spricht direkt per UPnP/SOAP im Heimnetz
 * mit Sonos-Lautsprechern und per HTTPS/SOAP mit Amazon Music SMAPI (ohne Backend).
 */
class SonosRepository(
    private val okHttpClient: OkHttpClient,
    private val soapClient: SonosSoapClient,
    private val ssdpDiscovery: SsdpDiscovery,
    private val amazonClient: AmazonSmapiClient,
    private val localStore: DirectLocalStore,
    private val credentialStore: SecureCredentialStore,
) {
    val preferences: StateFlow<AppPreferences> = credentialStore.preferences

    private val _activeStatus = MutableStateFlow<DeviceStatus?>(null)
    val activeStatus: StateFlow<DeviceStatus?> = _activeStatus.asStateFlow()

    private val _devices = MutableStateFlow<List<DeviceInfo>>(emptyList())
    val devices: StateFlow<List<DeviceInfo>> = _devices.asStateFlow()

    private val _groups = MutableStateFlow<List<SpeakerGroup>>(emptyList())
    val groups: StateFlow<List<SpeakerGroup>> = _groups.asStateFlow()

    private val _configuredSpeakers = MutableStateFlow(localStore.getConfiguredSpeakers())
    val configuredSpeakers: StateFlow<List<ConfiguredSpeaker>> = _configuredSpeakers.asStateFlow()

    private val _pollingActive = MutableStateFlow(false)
    val pollingActive: StateFlow<Boolean> = _pollingActive.asStateFlow()

    private val radioHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val poller = DirectPollingManager {
        val deviceId = currentDeviceId()
        if (deviceId.isBlank()) return@DirectPollingManager false
        val status = getDeviceStatus(deviceId).getOrNull()
        _pollingActive.value = status != null
        status?.isPlaying == true
    }

    fun startPolling() = poller.start()
    fun stopPolling() = poller.stop()
    fun setForeground(foreground: Boolean) = poller.setForeground(foreground)

    fun selectDevice(deviceId: String) {
        credentialStore.updateSelectedDeviceId(deviceId)
        poller.requestImmediateRefresh()
    }

    fun updateThemeMode(mode: ThemeMode) = credentialStore.updateThemeMode(mode)
    fun updateDynamicColor(enabled: Boolean) = credentialStore.updateDynamicColor(enabled)
    fun updateAmazonBannerDismissed(dismissed: Boolean) = credentialStore.updateAmazonBannerDismissed(dismissed)

    fun currentDeviceId(): String {
        val selected = credentialStore.current().selectedDeviceId
        val current = _devices.value
        if (selected.isNotBlank() && (current.isEmpty() || current.any { it.id == selected })) {
            return selected
        }
        return current.firstOrNull { it.online }?.id
            ?: current.firstOrNull()?.id
            ?: _configuredSpeakers.value.firstOrNull()?.let { it.cachedUid ?: it.ipAddress }
            ?: selected
    }

    fun hasAnyConfiguredSpeaker(): Boolean = _configuredSpeakers.value.isNotEmpty() || _devices.value.isNotEmpty()

    private fun resolveDevice(deviceId: String): DeviceInfo? {
        return _devices.value.firstOrNull { it.id == deviceId || it.ipAddress == deviceId }
    }

    private fun resolveSpeakerIp(deviceId: String): String {
        resolveDevice(deviceId)?.ipAddress?.takeIf { it.isNotBlank() }?.let { return it }
        localStore.getConfiguredSpeakers()
            .firstOrNull { it.cachedUid == deviceId || it.ipAddress == deviceId }
            ?.ipAddress
            ?.let { return it }
        if (UrlUtils.isValidIpv4(deviceId)) return deviceId
        throw SonosApiException(
            code = "DEVICE_UNREACHABLE",
            message = "Kein Sonos-Lautsprecher konfiguriert. Bitte füge zuerst eine IP-Adresse hinzu.",
            httpStatus = 503,
        )
    }

    private fun resolveCoordinatorIp(deviceId: String): String {
        val dev = resolveDevice(deviceId) ?: return resolveSpeakerIp(deviceId)
        if (!dev.isCoordinator && dev.coordinatorId.isNotBlank()) {
            _devices.value.firstOrNull { it.id == dev.coordinatorId && it.online }?.ipAddress?.let { return it }
        }
        return dev.ipAddress
    }

    private fun resolveRoomName(deviceId: String): String {
        return resolveDevice(deviceId)?.name
            ?: _configuredSpeakers.value.firstOrNull { it.cachedUid == deviceId || it.ipAddress == deviceId }
                ?.let { it.customName ?: it.cachedRoomName ?: it.ipAddress }
            ?: "Sonos"
    }

    private fun firstReachableSpeakerIp(): String? {
        return _devices.value.firstOrNull { it.online && it.ipAddress.isNotBlank() }?.ipAddress
            ?: _configuredSpeakers.value.firstOrNull()?.ipAddress
    }

    private suspend inline fun <T> runDirect(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(ApiErrorMapper.map(t))
        }
    }

    // Speaker Configuration & Household Discovery
    suspend fun addSpeaker(ipAddress: String, customName: String?): Result<DeviceListResponse> = runDirect {
        val normIp = UrlUtils.normalizeIpAddress(ipAddress)
        if (!UrlUtils.isValidIpv4(normIp)) {
            throw SonosApiException(
                code = "INVALID_IP",
                message = "Bitte gib eine gültige IPv4-Adresse ein (z. B. 192.168.1.50).",
                httpStatus = 422,
            )
        }
        val desc = soapClient.fetchDeviceDescription(normIp)
        localStore.upsertSpeaker(
            ConfiguredSpeaker(
                ipAddress = normIp,
                customName = customName?.trim()?.ifBlank { null },
                cachedUid = desc.uid,
                cachedRoomName = desc.roomName,
                cachedModel = desc.modelName,
            )
        )
        _configuredSpeakers.value = localStore.getConfiguredSpeakers()
        refreshDevicesInternal()
    }

    suspend fun updateSpeaker(oldIp: String, newIp: String, customName: String?): Result<DeviceListResponse> = runDirect {
        val normNew = UrlUtils.normalizeIpAddress(newIp)
        if (!UrlUtils.isValidIpv4(normNew)) {
            throw SonosApiException(
                code = "INVALID_IP",
                message = "Bitte gib eine gültige IPv4-Adresse ein (z. B. 192.168.1.50).",
                httpStatus = 422,
            )
        }
        // Probe new IP live before updating
        val desc = soapClient.fetchDeviceDescription(normNew)
        localStore.updateSpeaker(oldIp, normNew, customName)
        localStore.updateSpeakerMetadata(normNew, desc.uid, desc.roomName, desc.modelName)
        _configuredSpeakers.value = localStore.getConfiguredSpeakers()
        refreshDevicesInternal()
    }

    suspend fun removeSpeaker(ipOrUid: String): Result<DeviceListResponse> = runDirect {
        localStore.removeSpeaker(ipOrUid)
        _configuredSpeakers.value = localStore.getConfiguredSpeakers()
        refreshDevicesInternal()
    }

    suspend fun getDevices(): Result<DeviceListResponse> = runDirect {
        refreshDevicesInternal()
    }

    suspend fun discoverDevices(): Result<DeviceListResponse> = runDirect {
        val ssdpIps = ssdpDiscovery.discoverIps()
        val configuredIps = localStore.getConfiguredSpeakers().map { it.ipAddress }
        val candidateIps = (ssdpIps + configuredIps).distinct()

        // Save newly discovered SSDP speakers
        for (ip in ssdpIps) {
            if (configuredIps.none { it == ip }) {
                val desc = runCatching { soapClient.fetchDeviceDescription(ip) }.getOrNull()
                if (desc != null) {
                    localStore.upsertSpeaker(
                        ConfiguredSpeaker(
                            ipAddress = ip,
                            cachedUid = desc.uid,
                            cachedRoomName = desc.roomName,
                            cachedModel = desc.modelName,
                        )
                    )
                }
            }
        }
        // Also pull household peers from any reachable candidate IP
        for (ip in candidateIps) {
            val zgs = runCatching { soapClient.getZoneGroupState(ip) }.getOrNull()
            if (!zgs.isNullOrEmpty()) {
                zgs.flatMap { it.members }.forEach { member ->
                    val existing = localStore.getConfiguredSpeakers().firstOrNull { it.ipAddress == member.ipAddress }
                    if (existing == null) {
                        localStore.upsertSpeaker(
                            ConfiguredSpeaker(
                                ipAddress = member.ipAddress,
                                cachedUid = member.uuid,
                                cachedRoomName = member.zoneName,
                            )
                        )
                    }
                }
                break
            }
        }
        _configuredSpeakers.value = localStore.getConfiguredSpeakers()
        refreshDevicesInternal()
    }

    private suspend fun refreshDevicesInternal(): DeviceListResponse = coroutineScope {
        val configured = localStore.getConfiguredSpeakers()
        _configuredSpeakers.value = configured
        val configuredByIp = configured.associateBy { it.ipAddress }

        // Probe configured IPs concurrently
        val probedDescriptions = configured.map { cfg ->
            async(Dispatchers.IO) {
                cfg.ipAddress to runCatching { soapClient.fetchDeviceDescription(cfg.ipAddress) }.getOrNull()
            }
        }.awaitAll().toMap().toMutableMap()

        // Query ZoneGroupState from first reachable configured speaker
        val seedIp = probedDescriptions.entries.firstOrNull { it.value != null }?.key
        val zoneGroups: List<ZoneGroupInfo> = if (seedIp != null) {
            runCatching { soapClient.getZoneGroupState(seedIp) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        // Probe any household peers returned by GetZoneGroupState that weren't in configured list
        val peerIps = zoneGroups.flatMap { it.members }.map { it.ipAddress }.distinct()
            .filter { it !in probedDescriptions }
        val peerProbes = peerIps.map { ip ->
            async(Dispatchers.IO) {
                ip to runCatching { soapClient.fetchDeviceDescription(ip) }.getOrNull()
            }
        }.awaitAll()
        peerProbes.forEach { (ip, desc) ->
            probedDescriptions[ip] = desc
            if (desc != null && ip !in configuredByIp) {
                localStore.upsertSpeaker(
                    ConfiguredSpeaker(
                        ipAddress = ip,
                        cachedUid = desc.uid,
                        cachedRoomName = desc.roomName,
                        cachedModel = desc.modelName,
                    )
                )
            }
        }

        // Update cached metadata for reachable configured speakers
        probedDescriptions.forEach { (ip, desc) ->
            if (desc != null) {
                localStore.updateSpeakerMetadata(ip, desc.uid, desc.roomName, desc.modelName)
            }
        }
        val latestConfigured = localStore.getConfiguredSpeakers()
        _configuredSpeakers.value = latestConfigured
        val latestConfiguredByIp = latestConfigured.associateBy { it.ipAddress }

        val groupMembership = mutableMapOf<String, ZoneGroupInfo>()
        zoneGroups.forEach { zg ->
            zg.members.forEach { m -> groupMembership[m.uuid] = zg }
        }

        // Build DeviceInfo for all known IPs (keep unreachable configured speakers as online=false!)
        val allIps = (latestConfigured.map { it.ipAddress } + probedDescriptions.keys).distinct()
        val deviceList = allIps.map { ip ->
            async(Dispatchers.IO) {
                val cfg = latestConfiguredByIp[ip]
                val desc: SpeakerDescription? = probedDescriptions[ip]
                if (desc != null) {
                    val vol = runCatching { soapClient.getVolume(ip) }.getOrDefault(0)
                    val mute = runCatching { soapClient.getMute(ip) }.getOrDefault(false)
                    val zg = groupMembership[desc.uid]
                    val coordId = zg?.coordinatorId ?: desc.uid
                    val displayName = cfg?.customName?.takeIf { it.isNotBlank() } ?: desc.roomName
                    DeviceInfo(
                        id = desc.uid,
                        name = displayName,
                        ipAddress = ip,
                        modelName = desc.modelName,
                        modelNumber = desc.modelNumber,
                        firmwareVersion = desc.softwareVersion,
                        displayVersion = desc.displayVersion,
                        online = true,
                        isCoordinator = coordId == desc.uid,
                        coordinatorId = coordId,
                        volume = vol,
                        mute = mute,
                        groupId = zg?.id ?: desc.uid,
                        groupMembers = zg?.members?.map { it.uuid } ?: listOf(desc.uid),
                        customName = cfg?.customName,
                        isConfigured = cfg != null,
                    )
                } else {
                    val fallbackId = cfg?.cachedUid?.takeIf { it.isNotBlank() } ?: ip
                    val displayName = cfg?.customName?.takeIf { it.isNotBlank() }
                        ?: cfg?.cachedRoomName?.takeIf { it.isNotBlank() }
                        ?: ip
                    DeviceInfo(
                        id = fallbackId,
                        name = displayName,
                        ipAddress = ip,
                        modelName = cfg?.cachedModel.orEmpty(),
                        online = false,
                        isCoordinator = true,
                        coordinatorId = fallbackId,
                        groupId = fallbackId,
                        groupMembers = listOf(fallbackId),
                        customName = cfg?.customName,
                        isConfigured = cfg != null,
                    )
                }
            }
        }.awaitAll()

        val nameById = deviceList.associate { it.id to it.name }
        val ipById = deviceList.associate { it.id to it.ipAddress }

        // SpeakerGroups (only actual groups with >= 2 members)
        val groupList = zoneGroups.filter { it.members.size >= 2 }.map { zg ->
            val coordIp = ipById[zg.coordinatorId]
            val groupVol = if (coordIp != null) {
                runCatching { soapClient.getGroupVolume(coordIp) }.getOrDefault(0)
            } else 0
            val groupMute = if (coordIp != null) {
                runCatching { soapClient.getGroupMute(coordIp) }.getOrDefault(false)
            } else false
            SpeakerGroup(
                id = zg.id,
                coordinatorId = zg.coordinatorId,
                coordinatorName = nameById[zg.coordinatorId] ?: zg.members.first().zoneName,
                memberIds = zg.members.map { it.uuid },
                memberNames = zg.members.map { nameById[it.uuid] ?: it.zoneName },
                volume = groupVol,
                mute = groupMute,
            )
        }

        _devices.value = deviceList
        _groups.value = groupList
        DeviceListResponse(devices = deviceList, groups = groupList)
    }

    // Status & Sound
    suspend fun getDeviceStatus(deviceId: String): Result<DeviceStatus> = runDirect {
        val speakerIp = resolveSpeakerIp(deviceId)
        val coordIp = resolveCoordinatorIp(deviceId)
        val status = soapClient.getDeviceStatus(
            speakerIp = speakerIp,
            coordinatorIp = coordIp,
            deviceId = deviceId,
            roomName = resolveRoomName(deviceId),
        )
        if (deviceId == currentDeviceId() || credentialStore.current().selectedDeviceId.isBlank()) {
            _activeStatus.value = status
        }
        status
    }

    suspend fun getSoundSettings(deviceId: String): Result<SoundSettings> = runDirect {
        val ip = resolveSpeakerIp(deviceId)
        soapClient.getSoundSettings(ip, deviceId)
    }

    suspend fun updateSoundSettings(deviceId: String, request: UpdateSoundRequest): Result<SoundSettings> = runDirect {
        val ip = resolveSpeakerIp(deviceId)
        soapClient.updateSoundSettings(ip, deviceId, request)
    }

    // Groups
    suspend fun createGroup(coordinatorId: String, memberIds: List<String>): Result<SpeakerGroup> = runDirect {
        for (memberId in memberIds) {
            if (memberId == coordinatorId) continue
            val memberIp = resolveSpeakerIp(memberId)
            soapClient.setAvTransportUri(memberIp, "x-rincon:$coordinatorId", "")
        }
        val refreshed = refreshDevicesInternal()
        refreshed.groups.firstOrNull { it.coordinatorId == coordinatorId }
            ?: SpeakerGroup(
                id = coordinatorId,
                coordinatorId = coordinatorId,
                coordinatorName = resolveRoomName(coordinatorId),
                memberIds = (listOf(coordinatorId) + memberIds).distinct(),
                memberNames = (listOf(coordinatorId) + memberIds).distinct().map(::resolveRoomName),
            )
    }

    suspend fun removeGroupMember(coordinatorId: String, deviceId: String): Result<Unit> = runDirect {
        val memberIp = resolveSpeakerIp(deviceId)
        soapClient.becomeStandalone(memberIp)
        refreshDevicesInternal()
    }

    suspend fun setGroupVolume(coordinatorId: String, volume: Int): Result<Unit> = runDirect {
        val coordIp = resolveSpeakerIp(coordinatorId)
        soapClient.setGroupVolume(coordIp, volume)
        poller.requestImmediateRefresh()
    }

    suspend fun setGroupMute(coordinatorId: String, mute: Boolean): Result<Unit> = runDirect {
        val coordIp = resolveSpeakerIp(coordinatorId)
        soapClient.setGroupMute(coordIp, mute)
        poller.requestImmediateRefresh()
    }

    // Playback Control
    suspend fun play(deviceId: String): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.play(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun pause(deviceId: String): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.pause(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun stop(deviceId: String): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.stop(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun next(deviceId: String): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.next(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun previous(deviceId: String): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.previous(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun seek(deviceId: String, positionSeconds: Int): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.seekTime(coordIp, positionSeconds)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun setVolume(deviceId: String, volume: Int): Result<DeviceStatus> = runDirect {
        val speakerIp = resolveSpeakerIp(deviceId)
        soapClient.setVolume(speakerIp, volume)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun stepVolume(deviceId: String, delta: Int): Result<DeviceStatus> = runDirect {
        val speakerIp = resolveSpeakerIp(deviceId)
        val current = soapClient.getVolume(speakerIp)
        val target = (current + delta.coerceIn(-20, 20)).coerceIn(0, 100)
        soapClient.setVolume(speakerIp, target)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun setMute(deviceId: String, mute: Boolean): Result<DeviceStatus> = runDirect {
        val speakerIp = resolveSpeakerIp(deviceId)
        soapClient.setMute(speakerIp, mute)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun setMode(
        deviceId: String,
        shuffle: Boolean? = null,
        repeat: String? = null,
        crossfade: Boolean? = null,
    ): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        if (shuffle != null || repeat != null) {
            val current = _activeStatus.value
            val targetShuffle = shuffle ?: current?.shuffle ?: false
            val targetRepeat = repeat ?: current?.repeat ?: "OFF"
            soapClient.setPlayMode(coordIp, targetShuffle, targetRepeat)
        }
        if (crossfade != null) {
            soapClient.setCrossfade(coordIp, crossfade)
        }
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun setSleepTimer(deviceId: String, seconds: Int?): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.setSleepTimer(coordIp, seconds)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    private suspend fun fetchStatusNow(deviceId: String): DeviceStatus {
        val status = soapClient.getDeviceStatus(
            speakerIp = resolveSpeakerIp(deviceId),
            coordinatorIp = resolveCoordinatorIp(deviceId),
            deviceId = deviceId,
            roomName = resolveRoomName(deviceId),
        )
        if (deviceId == currentDeviceId()) {
            _activeStatus.value = status
        }
        return status
    }

    // Queue
    suspend fun getQueue(deviceId: String, start: Int = 0, count: Int = 100): Result<QueueResponse> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.getQueue(coordIp, deviceId, start, count)
    }

    suspend fun playQueueItem(deviceId: String, index: Int): Result<DeviceStatus> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        val coordId = resolveDevice(deviceId)?.coordinatorId?.ifBlank { deviceId } ?: deviceId
        val expectedQueueUri = "x-rincon-queue:$coordId#0"
        if (soapClient.getMediaUri(coordIp) != expectedQueueUri) {
            soapClient.setAvTransportUri(coordIp, expectedQueueUri, "")
        }
        soapClient.seekTrack(coordIp, index)
        soapClient.play(coordIp)
        poller.requestImmediateRefresh()
        fetchStatusNow(deviceId)
    }

    suspend fun removeQueueItem(deviceId: String, index: Int): Result<QueueResponse> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.removeTrackFromQueue(coordIp, index)
        soapClient.getQueue(coordIp, deviceId)
    }

    suspend fun reorderQueue(deviceId: String, fromIndex: Int, toIndex: Int): Result<QueueResponse> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.reorderTracksInQueue(coordIp, fromIndex, toIndex)
        soapClient.getQueue(coordIp, deviceId)
    }

    suspend fun clearQueue(deviceId: String): Result<Unit> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        soapClient.clearQueue(coordIp)
    }

    suspend fun saveQueue(deviceId: String, title: String): Result<SaveQueueResponse> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        runCatching {
            val assignedId = soapClient.saveQueue(coordIp, title)
            SaveQueueResponse(ok = true, savedAs = "sonos_playlist", title = title.trim(), id = assignedId)
        }.getOrElse {
            val queue = soapClient.getQueue(coordIp, deviceId)
            val saved = localStore.saveLocalPlaylist(title, queue.items)
            SaveQueueResponse(ok = true, savedAs = "local_playlist", title = saved.title, id = saved.id)
        }
    }

    // Amazon Music SMAPI Auth & Music
    fun getAmazonAuthStatus(): AmazonAuthStatus = amazonClient.authStatus()

    suspend fun beginAmazonAuth(): Result<AmazonAuthBeginResponse> = runDirect {
        val speakerIp = firstReachableSpeakerIp()
            ?: throw SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Bitte füge zuerst mindestens einen Sonos-Lautsprecher hinzu, bevor du Amazon Music verbindest.",
                httpStatus = 503,
            )
        amazonClient.beginAuthentication(speakerIp)
    }

    suspend fun completeAmazonAuth(): Result<AmazonAuthStatus> = runDirect {
        val speakerIp = firstReachableSpeakerIp()
            ?: throw SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Bitte stelle sicher, dass ein Sonos-Lautsprecher erreichbar ist.",
                httpStatus = 503,
            )
        amazonClient.completeAuthentication(speakerIp)
    }

    fun logoutAmazonAuth() {
        amazonClient.logout()
    }

    suspend fun getSearchCategories(): List<String> {
        val speakerIp = firstReachableSpeakerIp()
        val cats = amazonClient.getSearchCategories(speakerIp)
        return if ("all" in cats) cats else listOf("all") + cats
    }

    suspend fun searchMusic(
        query: String,
        category: String = "all",
        index: Int = 0,
        count: Int = 30,
    ): Result<MusicListResponse> = runDirect {
        val speakerIp = firstReachableSpeakerIp()
            ?: throw SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Bitte füge zuerst einen Sonos-Lautsprecher hinzu.",
                httpStatus = 503,
            )
        amazonClient.search(speakerIp, category, query, index, count)
    }

    suspend fun browseMusic(
        itemId: String = "root",
        index: Int = 0,
        count: Int = 50,
    ): Result<MusicListResponse> = runDirect {
        val speakerIp = firstReachableSpeakerIp()
            ?: throw SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Bitte füge zuerst einen Sonos-Lautsprecher hinzu.",
                httpStatus = 503,
            )
        amazonClient.browse(speakerIp, itemId, index, count)
    }

    suspend fun playMusic(
        deviceId: String,
        item: MusicItem,
        action: String = "play_now",
        shuffle: Boolean = false,
        contextContainer: MusicItem? = null,
    ): Result<PlayResult> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        val resolvable = amazonClient.verifyResolvable(coordIp, item.id, item.itemType)
        if (!resolvable) {
            throw SonosApiException(
                code = "NOT_FOUND",
                message = "„${item.title}“ konnte bei Amazon Music nicht aufgelöst werden.",
                httpStatus = 404,
            )
        }
        val endpoint = amazonClient.resolveServiceEndpoint(coordIp)
        val (uri, metadata) = SonosXmlUtils.buildAmazonPlayPayload(
            rawItemId = item.id,
            itemType = item.itemType,
            serviceId = endpoint.serviceId,
            serviceType = endpoint.serviceType,
        )
        val isContainer = !item.itemType.equals("track", ignoreCase = true) &&
            !item.itemType.equals("episode", ignoreCase = true) &&
            !item.itemType.equals("stream", ignoreCase = true)

        when (action) {
            "play_next" -> {
                soapClient.addUriToQueue(coordIp, uri, metadata, enqueueAsNext = true)
            }
            "add_to_queue" -> {
                soapClient.addUriToQueue(coordIp, uri, metadata, enqueueAsNext = false)
            }
            else -> {
                if (item.itemType.equals("stream", ignoreCase = true)) {
                    soapClient.setAvTransportUri(coordIp, uri, metadata)
                    soapClient.play(coordIp)
                } else {
                    val coordId = resolveDevice(deviceId)?.coordinatorId?.ifBlank { deviceId } ?: deviceId
                    val queueUri = "x-rincon-queue:$coordId#0"
                    val currentRepeat = runCatching { soapClient.getCurrentPlayMode(coordIp).second }
                        .getOrDefault(_activeStatus.value?.repeat ?: "OFF")

                    // Always disable shuffle before clearing/enqueuing so Sonos never re-shuffles the target index.
                    soapClient.setPlayMode(coordIp, shuffle = false, repeat = currentRepeat)

                    if (isContainer) {
                        soapClient.clearQueue(coordIp)
                        val firstTrack = soapClient.addUriToQueue(coordIp, uri, metadata)
                        soapClient.setAvTransportUri(coordIp, queueUri, "")
                        if (shuffle) {
                            soapClient.setPlayMode(coordIp, shuffle = true, repeat = currentRepeat)
                            soapClient.play(coordIp)
                        } else {
                            soapClient.seekTrack(coordIp, (firstTrack - 1).coerceAtLeast(0))
                            soapClient.play(coordIp)
                        }
                    } else {
                        val startedInContext = if (
                            contextContainer != null &&
                            contextContainer.canPlay &&
                            (contextContainer.itemType.equals("playlist", ignoreCase = true) ||
                                contextContainer.itemType.equals("album", ignoreCase = true))
                        ) {
                            runCatching {
                                val (parentUri, parentMeta) = SonosXmlUtils.buildAmazonPlayPayload(
                                    rawItemId = contextContainer.id,
                                    itemType = contextContainer.itemType,
                                    serviceId = endpoint.serviceId,
                                    serviceType = endpoint.serviceType,
                                )
                                soapClient.clearQueue(coordIp)
                                soapClient.addUriToQueue(coordIp, parentUri, parentMeta)
                                val queue = soapClient.getQueue(coordIp, deviceId, start = 0, count = 200)
                                val matchedIndex = findTrackIndexInQueue(queue.items, item)
                                if (matchedIndex >= 0) {
                                    soapClient.setAvTransportUri(coordIp, queueUri, "")
                                    soapClient.seekTrack(coordIp, matchedIndex)
                                    soapClient.play(coordIp)
                                    true
                                } else {
                                    false
                                }
                            }.getOrDefault(false)
                        } else {
                            false
                        }

                        if (!startedInContext) {
                            soapClient.clearQueue(coordIp)
                            soapClient.addUriToQueue(coordIp, uri, metadata)
                            soapClient.setAvTransportUri(coordIp, queueUri, "")
                            soapClient.seekTrack(coordIp, 0)
                            soapClient.play(coordIp)
                        }
                    }
                }
                localStore.recordRecentPlay(
                    RecentPlayItem(
                        id = UUID.randomUUID().toString(),
                        title = item.title,
                        subtitle = item.subtitle ?: item.artist,
                        kind = "music_item",
                        service = "amazon",
                        itemId = item.id,
                        itemType = item.itemType,
                        albumArtUrl = item.albumArtUrl,
                        playedAt = Instant.now().toString(),
                    )
                )
            }
        }
        poller.requestImmediateRefresh()
        val status = runCatching { fetchStatusNow(deviceId) }.getOrNull()
        PlayResult(ok = true, deviceId = deviceId, message = "Spielt: ${item.title}", status = status)
    }

    // Favorites & Recent Plays
    suspend fun getSonosFavorites(): Result<List<FavoriteItem>> = runDirect {
        val ip = firstReachableSpeakerIp() ?: return@runDirect emptyList()
        soapClient.getFavorites(ip)
    }

    fun getCustomFavorites(): List<FavoriteItem> = localStore.getCustomFavorites()

    fun createCustomFavorite(
        title: String,
        subtitle: String?,
        kind: String = "music_item",
        uri: String? = null,
        albumArtUrl: String? = null,
        isQuickTile: Boolean = false,
        itemId: String? = null,
        itemType: String? = null,
        service: String? = null,
    ): FavoriteItem {
        return localStore.addCustomFavorite(
            FavoriteItem(
                id = UUID.randomUUID().toString(),
                source = "custom",
                title = title.trim(),
                subtitle = subtitle?.trim()?.ifBlank { null },
                kind = kind,
                uri = uri?.trim()?.ifBlank { null },
                albumArtUrl = albumArtUrl,
                playable = true,
                isQuickTile = isQuickTile,
                itemId = itemId,
                itemType = itemType,
                service = service,
            )
        )
    }

    fun updateCustomFavorite(
        favoriteId: String,
        title: String? = null,
        subtitle: String? = null,
        isQuickTile: Boolean? = null,
    ): FavoriteItem? = localStore.updateCustomFavorite(favoriteId, title, subtitle, isQuickTile)

    fun deleteCustomFavorite(favoriteId: String) = localStore.deleteCustomFavorite(favoriteId)

    suspend fun playFavorite(deviceId: String, favorite: FavoriteItem): Result<PlayResult> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        if (!favorite.playable) {
            throw SonosApiException("NOT_SUPPORTED", "Dieser Favorit kann nicht direkt abgespielt werden.", 400)
        }
        when {
            !favorite.itemId.isNullOrBlank() && favorite.service.equals("amazon", ignoreCase = true) -> {
                val musicItem = MusicItem(
                    id = favorite.itemId,
                    itemType = favorite.itemType ?: "playlist",
                    title = favorite.title,
                    subtitle = favorite.subtitle,
                    albumArtUrl = favorite.albumArtUrl,
                    service = "amazon",
                )
                return@runDirect playMusic(deviceId, musicItem, "play_now", false).getOrThrow()
            }
            favorite.kind == "radio" || favorite.kind == "stream" -> {
                val uri = favorite.uri ?: throw SonosApiException("NOT_FOUND", "Keine Stream-URL vorhanden.", 404)
                val meta = favorite.meta ?: SonosXmlUtils.buildStreamDidlMetadata(favorite.title)
                soapClient.setAvTransportUri(coordIp, uri, meta)
                soapClient.play(coordIp)
            }
            favorite.kind == "container" && !favorite.uri.isNullOrBlank() -> {
                soapClient.clearQueue(coordIp)
                soapClient.addUriToQueue(coordIp, favorite.uri, favorite.meta.orEmpty())
                val coordId = resolveDevice(deviceId)?.coordinatorId?.ifBlank { deviceId } ?: deviceId
                soapClient.setAvTransportUri(coordIp, "x-rincon-queue:$coordId#0", "")
                soapClient.seekTrack(coordIp, 0)
                soapClient.play(coordIp)
            }
            !favorite.uri.isNullOrBlank() -> {
                soapClient.setAvTransportUri(coordIp, favorite.uri, favorite.meta.orEmpty())
                soapClient.play(coordIp)
            }
            else -> throw SonosApiException("NOT_SUPPORTED", "Favorit enthält keine abspielbare Adresse.", 400)
        }
        localStore.recordRecentPlay(
            RecentPlayItem(
                id = UUID.randomUUID().toString(),
                title = favorite.title,
                subtitle = favorite.subtitle,
                kind = favorite.kind,
                service = favorite.service,
                itemId = favorite.itemId,
                itemType = favorite.itemType,
                uri = favorite.uri,
                albumArtUrl = favorite.albumArtUrl,
                playedAt = Instant.now().toString(),
            )
        )
        poller.requestImmediateRefresh()
        val status = runCatching { fetchStatusNow(deviceId) }.getOrNull()
        PlayResult(ok = true, deviceId = deviceId, message = "Spielt: ${favorite.title}", status = status)
    }

    fun getRecent(limit: Int = 20): List<RecentPlayItem> = localStore.getRecentPlays(limit)

    // Radio
    fun getRadioStations(): List<RadioStation> = localStore.getRadioStations()

    suspend fun validateRadioStream(streamUrl: String): ValidateRadioResponse = withContext(Dispatchers.IO) {
        val cleaned = streamUrl.trim()
        if (!UrlUtils.isValidStreamUrl(cleaned)) {
            return@withContext ValidateRadioResponse(
                valid = false,
                error = "Bitte eine gültige http:// oder https:// Stream-URL eingeben.",
            )
        }
        val headReq = Request.Builder().url(cleaned).head().build()
        val result = runCatching {
            radioHttpClient.newCall(headReq).execute().use { resp ->
                if (resp.code == 405 || resp.code == 403) {
                    null
                } else {
                    ValidateRadioResponse(
                        valid = resp.isSuccessful,
                        contentType = resp.header("Content-Type"),
                        statusCode = resp.code,
                        error = if (resp.isSuccessful) null else "HTTP ${resp.code}",
                    )
                }
            }
        }.getOrNull()
        if (result != null) return@withContext result

        val rangeReq = Request.Builder()
            .url(cleaned)
            .header("Range", "bytes=0-0")
            .get()
            .build()
        runCatching {
            radioHttpClient.newCall(rangeReq).execute().use { resp ->
                ValidateRadioResponse(
                    valid = resp.isSuccessful || resp.code == 206,
                    contentType = resp.header("Content-Type"),
                    statusCode = resp.code,
                    error = if (resp.isSuccessful || resp.code == 206) null else "HTTP ${resp.code}",
                )
            }
        }.getOrElse { err ->
            ValidateRadioResponse(valid = false, error = err.message ?: "Stream nicht erreichbar")
        }
    }

    suspend fun createRadioStation(
        name: String,
        streamUrl: String,
        genre: String?,
        validate: Boolean = true,
    ): Result<RadioStation> = runDirect {
        val cleanedUrl = streamUrl.trim()
        if (!UrlUtils.isValidStreamUrl(cleanedUrl)) {
            throw SonosApiException(
                code = "INVALID_STREAM_URL",
                message = "Die Stream-Adresse muss mit http:// oder https:// beginnen.",
                httpStatus = 400,
            )
        }
        val validation = if (validate) validateRadioStream(cleanedUrl) else null
        localStore.addRadioStation(
            RadioStation(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                streamUrl = cleanedUrl,
                genre = genre?.trim()?.ifBlank { null },
                source = "custom",
                lastOk = validation?.valid,
                lastError = validation?.error,
                contentType = validation?.contentType,
            )
        )
    }

    fun deleteRadioStation(stationId: String) = localStore.deleteRadioStation(stationId)

    suspend fun playRadio(
        deviceId: String,
        streamUrl: String,
        name: String,
        stationId: String? = null,
    ): Result<PlayResult> = runDirect {
        val coordIp = resolveCoordinatorIp(deviceId)
        val cleanedUrl = streamUrl.trim()
        val sonosUri = if (cleanedUrl.startsWith("http://", ignoreCase = true) ||
            cleanedUrl.startsWith("https://", ignoreCase = true)
        ) {
            "x-rincon-mp3radio://${cleanedUrl.substringAfter("://")}"
        } else {
            cleanedUrl
        }
        val meta = SonosXmlUtils.buildStreamDidlMetadata(name)
        soapClient.setAvTransportUri(coordIp, sonosUri, meta)
        soapClient.play(coordIp)
        if (stationId != null) {
            localStore.updateRadioStation(stationId, lastOk = true, lastError = "")
        }
        localStore.recordRecentPlay(
            RecentPlayItem(
                id = UUID.randomUUID().toString(),
                title = name,
                subtitle = "Radio",
                kind = "radio",
                service = "radio",
                uri = cleanedUrl,
                playedAt = Instant.now().toString(),
            )
        )
        poller.requestImmediateRefresh()
        val status = runCatching { fetchStatusNow(deviceId) }.getOrNull()
        PlayResult(ok = true, deviceId = deviceId, message = "Spielt Radio: $name", status = status)
    }

    suspend fun importSonosRadio(): Result<ImportSonosRadioResponse> = runDirect {
        val ip = firstReachableSpeakerIp()
            ?: throw SonosApiException("DEVICE_UNREACHABLE", "Kein Sonos-Lautsprecher erreichbar.", 503)
        val favs = soapClient.getFavorites(ip)
        val existingUrls = localStore.getRadioStations().map { it.streamUrl.lowercase() }.toSet()
        var imported = 0
        var skipped = 0
        favs.filter { it.kind == "stream" && !it.uri.isNullOrBlank() }.forEach { fav ->
            val url = fav.uri!!.trim()
            if (url.lowercase() in existingUrls) {
                skipped++
            } else {
                localStore.addRadioStation(
                    RadioStation(
                        id = UUID.randomUUID().toString(),
                        name = fav.title,
                        streamUrl = url,
                        logoUrl = fav.albumArtUrl,
                        genre = "TuneIn",
                        source = "sonos",
                    )
                )
                imported++
            }
        }
        ImportSonosRadioResponse(
            imported = imported,
            skipped = skipped,
            stations = localStore.getRadioStations(),
        )
    }

    fun asApiError(throwable: Throwable): SonosApiException = ApiErrorMapper.map(throwable)

    companion object {
        internal fun findTrackIndexInQueue(queueItems: List<QueueItem>, target: MusicItem): Int {
            val encodedId = SonosXmlUtils.percentEncodeRfc3986(target.id)
            if (encodedId.isNotBlank()) {
                val byEncodedId = queueItems.indexOfFirst { q ->
                    q.uri.contains(encodedId, ignoreCase = true)
                }
                if (byEncodedId >= 0) return byEncodedId
            }
            val rawIdIndex = if (target.id.isNotBlank()) {
                queueItems.indexOfFirst { q -> q.uri.contains(target.id, ignoreCase = true) }
            } else {
                -1
            }
            if (rawIdIndex >= 0) return rawIdIndex

            val targetTitle = target.title.trim()
            val targetArtist = target.artist?.trim().orEmpty()
            if (targetTitle.isNotEmpty() && targetArtist.isNotEmpty()) {
                val byTitleAndArtist = queueItems.indexOfFirst { q ->
                    q.title.trim().equals(targetTitle, ignoreCase = true) &&
                        q.artist.trim().equals(targetArtist, ignoreCase = true)
                }
                if (byTitleAndArtist >= 0) return byTitleAndArtist
            }
            if (targetTitle.isNotEmpty()) {
                return queueItems.indexOfFirst { q ->
                    q.title.trim().equals(targetTitle, ignoreCase = true)
                }
            }
            return -1
        }
    }
}
