package de.sonosmusiccontroller.app.data.direct

import de.sonosmusiccontroller.app.data.api.SonosApiException
import de.sonosmusiccontroller.app.data.api.UrlUtils
import de.sonosmusiccontroller.app.data.model.AudioInputInfo
import de.sonosmusiccontroller.app.data.model.DeviceHardwareSettings
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.LocalLibraryItem
import de.sonosmusiccontroller.app.data.model.LocalLibraryResponse
import de.sonosmusiccontroller.app.data.model.QueueItem
import de.sonosmusiccontroller.app.data.model.QueueResponse
import de.sonosmusiccontroller.app.data.model.SonosAlarm
import de.sonosmusiccontroller.app.data.model.SonosPlaylist
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.TrackInfo
import de.sonosmusiccontroller.app.data.model.UpdateSoundRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

data class SpeakerDescription(
    val uid: String,
    val roomName: String,
    val modelName: String,
    val modelNumber: String,
    val softwareVersion: String,
    val displayVersion: String,
    val ipAddress: String,
)

class SonosSoapClient(
    baseClient: OkHttpClient,
    private val port: Int = 1400,
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    private val xmlMediaType = "text/xml; charset=\"utf-8\"".toMediaType()

    suspend fun fetchDeviceDescription(ip: String): SpeakerDescription = withContext(Dispatchers.IO) {
        val normIp = UrlUtils.normalizeIpAddress(ip)
        val url = "http://$normIp:$port/xml/device_description.xml"
        val req = Request.Builder().url(url).get().build()
        val body = executeRequest(req, normIp)
        val doc = SonosXmlUtils.parseXml(body)
        val deviceEl = SonosXmlUtils.findFirstDescendant(doc.documentElement, "device")
            ?: throw SonosApiException("UPNP_ERROR", "Ungültige Gerätebeschreibung von $normIp.", 502)
        val rawUdn = SonosXmlUtils.childText(deviceEl, "UDN").orEmpty()
        val uid = rawUdn.removePrefix("uuid:").ifBlank { "RINCON_${normIp.replace('.', '_')}" }
        SpeakerDescription(
            uid = uid,
            roomName = SonosXmlUtils.childText(deviceEl, "roomName").orEmpty().ifBlank { normIp },
            modelName = SonosXmlUtils.childText(deviceEl, "modelName").orEmpty(),
            modelNumber = SonosXmlUtils.childText(deviceEl, "modelNumber").orEmpty(),
            softwareVersion = SonosXmlUtils.childText(deviceEl, "softwareVersion").orEmpty(),
            displayVersion = SonosXmlUtils.childText(deviceEl, "displayVersion").orEmpty(),
            ipAddress = normIp,
        )
    }

    suspend fun call(
        ip: String,
        controlPath: String,
        serviceType: String,
        action: String,
        params: Map<String, String> = emptyMap(),
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val normIp = UrlUtils.normalizeIpAddress(ip)
        val serviceUrn = "urn:schemas-upnp-org:service:$serviceType:1"
        val paramsXml = params.entries.joinToString("") { (k, v) ->
            "<$k>${SonosXmlUtils.xmlEscape(v)}</$k>"
        }
        val envelope = buildString {
            append("""<?xml version="1.0"?>""")
            append("""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """)
            append("""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
            append("""<s:Body><u:$action xmlns:u="$serviceUrn">$paramsXml</u:$action></s:Body>""")
            append("""</s:Envelope>""")
        }
        val request = Request.Builder()
            .url("http://$normIp:$port$controlPath")
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPACTION", "\"$serviceUrn#$action\"")
            .post(envelope.toRequestBody(xmlMediaType))
            .build()

        val (code, responseText) = executeRequestWithCode(request, normIp)
        if (responseText.isBlank()) {
            if (code in 200..299) return@withContext emptyMap()
            throw SonosApiException("UPNP_ERROR", "Leere Antwort vom Lautsprecher ($code).", 502)
        }
        val doc = SonosXmlUtils.parseXml(responseText)
        val fault = SonosXmlUtils.parseSoapFault(doc)
        if (fault != null) {
            val detail = listOfNotNull(
                fault.upnpErrorCode?.let { "Code $it" },
                fault.upnpErrorDescription?.takeIf { it.isNotBlank() },
            ).joinToString(": ")
            val msg = if (detail.isNotBlank()) {
                "Sonos hat den Befehl abgelehnt ($detail)."
            } else {
                "Sonos hat den Befehl abgelehnt (${fault.faultString.ifBlank { action }})."
            }
            throw SonosApiException("UPNP_ERROR", msg, 502)
        }
        if (code !in 200..299) {
            throw SonosApiException("UPNP_ERROR", "HTTP-Fehler $code vom Lautsprecher.", 502)
        }
        SonosXmlUtils.parseSoapResponseValues(doc, "${action}Response")
    }

    // Topology
    suspend fun getZoneGroupState(ip: String): List<ZoneGroupInfo> {
        val values = call(
            ip = ip,
            controlPath = "/ZoneGroupTopology/Control",
            serviceType = "ZoneGroupTopology",
            action = "GetZoneGroupState",
        )
        val innerXml = values["ZoneGroupState"].orEmpty()
        return SonosXmlUtils.parseZoneGroupState(innerXml)
    }

    // Properties
    suspend fun getHouseholdId(ip: String): String {
        val values = call(
            ip = ip,
            controlPath = "/DeviceProperties/Control",
            serviceType = "DeviceProperties",
            action = "GetHouseholdID",
        )
        return values["CurrentHouseholdID"].orEmpty()
    }

    suspend fun getSonosDeviceId(ip: String): String {
        val values = call(
            ip = ip,
            controlPath = "/SystemProperties/Control",
            serviceType = "SystemProperties",
            action = "GetString",
            params = mapOf("VariableName" to "R_TrialZPSerial"),
        )
        return values["StringValue"].orEmpty()
    }

    suspend fun listAvailableServices(ip: String): List<MusicServiceDescriptor> {
        val values = call(
            ip = ip,
            controlPath = "/MusicServices/Control",
            serviceType = "MusicServices",
            action = "ListAvailableServices",
        )
        val innerXml = values["AvailableServiceDescriptorList"].orEmpty()
        return SonosXmlUtils.parseAvailableServices(innerXml)
    }

    // Volume & Mute
    suspend fun getVolume(ip: String, channel: String = "Master"): Int {
        val values = call(
            ip = ip,
            controlPath = "/MediaRenderer/RenderingControl/Control",
            serviceType = "RenderingControl",
            action = "GetVolume",
            params = mapOf("InstanceID" to "0", "Channel" to channel),
        )
        return values["CurrentVolume"]?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }

    suspend fun setVolume(ip: String, volume: Int, channel: String = "Master") {
        call(
            ip = ip,
            controlPath = "/MediaRenderer/RenderingControl/Control",
            serviceType = "RenderingControl",
            action = "SetVolume",
            params = mapOf(
                "InstanceID" to "0",
                "Channel" to channel,
                "DesiredVolume" to volume.coerceIn(0, 100).toString(),
            ),
        )
    }

    suspend fun getMute(ip: String): Boolean {
        val values = call(
            ip = ip,
            controlPath = "/MediaRenderer/RenderingControl/Control",
            serviceType = "RenderingControl",
            action = "GetMute",
            params = mapOf("InstanceID" to "0", "Channel" to "Master"),
        )
        return values["CurrentMute"] == "1" || values["CurrentMute"].equals("true", ignoreCase = true)
    }

    suspend fun setMute(ip: String, mute: Boolean) {
        call(
            ip = ip,
            controlPath = "/MediaRenderer/RenderingControl/Control",
            serviceType = "RenderingControl",
            action = "SetMute",
            params = mapOf(
                "InstanceID" to "0",
                "Channel" to "Master",
                "DesiredMute" to if (mute) "1" else "0",
            ),
        )
    }

    // Group Rendering Control
    suspend fun getGroupVolume(coordinatorIp: String): Int {
        val values = call(
            ip = coordinatorIp,
            controlPath = "/MediaRenderer/GroupRenderingControl/Control",
            serviceType = "GroupRenderingControl",
            action = "GetGroupVolume",
            params = mapOf("InstanceID" to "0"),
        )
        return values["CurrentVolume"]?.toIntOrNull()?.coerceIn(0, 100) ?: 0
    }

    suspend fun setGroupVolume(coordinatorIp: String, volume: Int) {
        call(
            ip = coordinatorIp,
            controlPath = "/MediaRenderer/GroupRenderingControl/Control",
            serviceType = "GroupRenderingControl",
            action = "SetGroupVolume",
            params = mapOf(
                "InstanceID" to "0",
                "DesiredVolume" to volume.coerceIn(0, 100).toString(),
            ),
        )
    }

    suspend fun getGroupMute(coordinatorIp: String): Boolean {
        val values = call(
            ip = coordinatorIp,
            controlPath = "/MediaRenderer/GroupRenderingControl/Control",
            serviceType = "GroupRenderingControl",
            action = "GetGroupMute",
            params = mapOf("InstanceID" to "0"),
        )
        return values["CurrentMute"] == "1" || values["CurrentMute"].equals("true", ignoreCase = true)
    }

    suspend fun setGroupMute(coordinatorIp: String, mute: Boolean) {
        call(
            ip = coordinatorIp,
            controlPath = "/MediaRenderer/GroupRenderingControl/Control",
            serviceType = "GroupRenderingControl",
            action = "SetGroupMute",
            params = mapOf(
                "InstanceID" to "0",
                "DesiredMute" to if (mute) "1" else "0",
            ),
        )
    }

    // Sound EQ with per-capability probing
    suspend fun getSoundSettings(ip: String, deviceId: String): SoundSettings {
        val bass = runCatching {
            call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "GetBass",
                mapOf("InstanceID" to "0"),
            )["CurrentBass"]?.toIntOrNull()
        }.getOrNull()

        val treble = runCatching {
            call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "GetTreble",
                mapOf("InstanceID" to "0"),
            )["CurrentTreble"]?.toIntOrNull()
        }.getOrNull()

        val loudness = runCatching {
            val raw = call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "GetLoudness",
                mapOf("InstanceID" to "0", "Channel" to "Master"),
            )["CurrentLoudness"]
            raw == "1" || raw.equals("true", ignoreCase = true)
        }.getOrNull()

        val balance = runCatching {
            val lf = getVolume(ip, "LF")
            val rf = getVolume(ip, "RF")
            SonosXmlUtils.channelsToBalance(lf, rf)
        }.getOrNull()

        return SoundSettings(
            deviceId = deviceId,
            bass = bass,
            treble = treble,
            loudness = loudness,
            balance = balance,
            supportsBass = bass != null,
            supportsTreble = treble != null,
            supportsLoudness = loudness != null,
            supportsBalance = balance != null,
        )
    }

    suspend fun updateSoundSettings(ip: String, deviceId: String, request: UpdateSoundRequest): SoundSettings {
        request.bass?.let { bass ->
            call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "SetBass",
                mapOf("InstanceID" to "0", "DesiredBass" to bass.coerceIn(-10, 10).toString()),
            )
        }
        request.treble?.let { treble ->
            call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "SetTreble",
                mapOf("InstanceID" to "0", "DesiredTreble" to treble.coerceIn(-10, 10).toString()),
            )
        }
        request.loudness?.let { loudness ->
            call(
                ip,
                "/MediaRenderer/RenderingControl/Control",
                "RenderingControl",
                "SetLoudness",
                mapOf(
                    "InstanceID" to "0",
                    "Channel" to "Master",
                    "DesiredLoudness" to if (loudness) "1" else "0",
                ),
            )
        }
        request.balance?.let { balance ->
            val (lf, rf) = SonosXmlUtils.balanceToChannels(balance)
            setVolume(ip, lf, "LF")
            setVolume(ip, rf, "RF")
        }
        return getSoundSettings(ip, deviceId)
    }

    // AVTransport Control
    suspend fun play(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Play",
            mapOf("InstanceID" to "0", "Speed" to "1"),
        )
    }

    suspend fun pause(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Pause",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun stop(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Stop",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun next(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Next",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun previous(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Previous",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun seekTime(coordinatorIp: String, positionSeconds: Int) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Seek",
            mapOf(
                "InstanceID" to "0",
                "Unit" to "REL_TIME",
                "Target" to SonosXmlUtils.formatHhMmSs(positionSeconds),
            ),
        )
    }

    suspend fun seekTrack(coordinatorIp: String, zeroBasedIndex: Int) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "Seek",
            mapOf(
                "InstanceID" to "0",
                "Unit" to "TRACK_NR",
                "Target" to (zeroBasedIndex.coerceAtLeast(0) + 1).toString(),
            ),
        )
    }

    suspend fun setAvTransportUri(coordinatorIp: String, uri: String, metadata: String = "") {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "SetAVTransportURI",
            mapOf(
                "InstanceID" to "0",
                "CurrentURI" to uri,
                "CurrentURIMetaData" to metadata,
            ),
        )
    }

    suspend fun becomeStandalone(ip: String) {
        call(
            ip,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "BecomeCoordinatorOfStandaloneGroup",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun getMediaInfo(coordinatorIp: String): Map<String, String> {
        return runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetMediaInfo",
                mapOf("InstanceID" to "0"),
            )
        }.getOrDefault(emptyMap())
    }

    suspend fun getMediaUri(coordinatorIp: String): String {
        return getMediaInfo(coordinatorIp)["CurrentURI"].orEmpty()
    }

    suspend fun getCurrentPlayMode(coordinatorIp: String): Pair<Boolean, String> {
        return runCatching {
            val raw = call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetTransportSettings",
                mapOf("InstanceID" to "0"),
            )["PlayMode"]
            decodePlayMode(raw)
        }.getOrDefault(false to "OFF")
    }

    suspend fun setPlayMode(coordinatorIp: String, shuffle: Boolean, repeat: String) {
        val mode = encodePlayMode(shuffle, repeat)
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "SetPlayMode",
            mapOf("InstanceID" to "0", "NewPlayMode" to mode),
        )
    }

    suspend fun setCrossfade(coordinatorIp: String, enabled: Boolean) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "SetCrossfadeMode",
            mapOf("InstanceID" to "0", "CrossfadeMode" to if (enabled) "1" else "0"),
        )
    }

    suspend fun setSleepTimer(coordinatorIp: String, seconds: Int?) {
        val duration = if (seconds == null || seconds <= 0) "" else SonosXmlUtils.formatHhMmSs(seconds)
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "ConfigureSleepTimer",
            mapOf("InstanceID" to "0", "NewSleepTimerDuration" to duration),
        )
    }

    // Queue
    suspend fun getQueue(coordinatorIp: String, deviceId: String, start: Int = 0, count: Int = 100): QueueResponse {
        val values = call(
            ip = coordinatorIp,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "Browse",
            params = mapOf(
                "ObjectID" to "Q:0",
                "BrowseFlag" to "BrowseDirectChildren",
                "Filter" to "dc:title,res,dc:creator,upnp:album,upnp:albumArtURI",
                "StartingIndex" to start.coerceAtLeast(0).toString(),
                "RequestedCount" to count.coerceIn(1, 500).toString(),
                "SortCriteria" to "",
            ),
        )
        val currentTrackNumber = runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetPositionInfo",
                mapOf("InstanceID" to "0"),
            )["Track"]?.toIntOrNull() ?: 0
        }.getOrDefault(0)

        val entries = SonosXmlUtils.parseDidlLite(values["Result"].orEmpty())
        val total = values["TotalMatches"]?.toIntOrNull() ?: entries.size
        val items = entries.mapIndexed { offset, entry ->
            val index = start + offset
            QueueItem(
                index = index,
                title = entry.title,
                artist = entry.creator,
                album = entry.album,
                albumArtUrl = UrlUtils.resolveSpeakerArtworkUrl(entry.albumArtUri, coordinatorIp),
                durationSeconds = SonosXmlUtils.parseHhMmSs(entry.resDuration),
                uri = entry.resUri.orEmpty(),
                isCurrent = currentTrackNumber > 0 && (index + 1) == currentTrackNumber,
            )
        }
        return QueueResponse(deviceId = deviceId, total = total, items = items)
    }

    suspend fun addUriToQueue(
        coordinatorIp: String,
        uri: String,
        metadata: String,
        desiredFirstTrackNumber: Int = 0,
        enqueueAsNext: Boolean = false,
    ): Int {
        val values = call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "AddURIToQueue",
            mapOf(
                "InstanceID" to "0",
                "EnqueuedURI" to uri,
                "EnqueuedURIMetaData" to metadata,
                "DesiredFirstTrackNumberEnqueued" to desiredFirstTrackNumber.coerceAtLeast(0).toString(),
                "EnqueueAsNext" to if (enqueueAsNext) "1" else "0",
            ),
        )
        return values["FirstTrackNumberEnqueued"]?.toIntOrNull() ?: 1
    }

    suspend fun removeTrackFromQueue(coordinatorIp: String, zeroBasedIndex: Int) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "RemoveTrackFromQueue",
            mapOf(
                "InstanceID" to "0",
                "ObjectID" to "Q:0/${zeroBasedIndex.coerceAtLeast(0) + 1}",
                "UpdateID" to "0",
            ),
        )
    }

    suspend fun clearQueue(coordinatorIp: String) {
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "RemoveAllTracksFromQueue",
            mapOf("InstanceID" to "0"),
        )
    }

    suspend fun reorderTracksInQueue(coordinatorIp: String, fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val insertBefore = SonosXmlUtils.computeReorderInsertBefore(fromIndex, toIndex)
        call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "ReorderTracksInQueue",
            mapOf(
                "InstanceID" to "0",
                "StartingIndex" to (fromIndex + 1).toString(),
                "NumberOfTracks" to "1",
                "InsertBefore" to insertBefore.toString(),
                "UpdateID" to "0",
            ),
        )
    }

    suspend fun saveQueue(coordinatorIp: String, title: String): String {
        val values = call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "SaveQueue",
            mapOf("InstanceID" to "0", "Title" to title.trim(), "ObjectID" to ""),
        )
        return values["AssignedObjectID"].orEmpty()
    }

    // Sonos Favorites (FV:2)
    suspend fun getFavorites(ip: String): List<FavoriteItem> {
        val values = call(
            ip = ip,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "Browse",
            params = mapOf(
                "ObjectID" to "FV:2",
                "BrowseFlag" to "BrowseDirectChildren",
                "Filter" to "dc:title,res,dc:creator,upnp:album,upnp:albumArtURI,r:resMD",
                "StartingIndex" to "0",
                "RequestedCount" to "200",
                "SortCriteria" to "",
            ),
        )
        val entries = SonosXmlUtils.parseDidlLite(values["Result"].orEmpty())
        return entries.map { entry -> classifyFavorite(entry, ip) }
    }

    // Sonos Playlists (SQ:)
    suspend fun getSonosPlaylists(ip: String): List<SonosPlaylist> {
        val values = call(
            ip = ip,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "Browse",
            params = mapOf(
                "ObjectID" to "SQ:",
                "BrowseFlag" to "BrowseDirectChildren",
                "Filter" to "*",
                "StartingIndex" to "0",
                "RequestedCount" to "200",
                "SortCriteria" to "",
            ),
        )
        val entries = SonosXmlUtils.parseDidlLite(values["Result"].orEmpty())
        return entries.mapNotNull { entry ->
            if (entry.resUri.isNullOrBlank() && entry.id.isBlank()) return@mapNotNull null
            val uri = entry.resUri ?: "file:///jffs/settings/savedqueues.rsq#${entry.id.substringAfter(':', "")}"
            SonosPlaylist(
                id = entry.id.ifBlank { uri },
                title = entry.title.ifBlank { "Sonos-Playlist" },
                uri = uri,
                albumArtUrl = UrlUtils.resolveSpeakerArtworkUrl(entry.albumArtUri, ip),
            )
        }
    }

    suspend fun getSonosPlaylistTracks(
        ip: String,
        objectId: String,
        start: Int = 0,
        count: Int = 100,
    ): QueueResponse {
        val safeStart = start.coerceAtLeast(0)
        val values = call(
            ip = ip,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "Browse",
            params = mapOf(
                "ObjectID" to objectId,
                "BrowseFlag" to "BrowseDirectChildren",
                "Filter" to "dc:title,res,dc:creator,upnp:album,upnp:albumArtURI",
                "StartingIndex" to safeStart.toString(),
                "RequestedCount" to count.coerceIn(1, 500).toString(),
                "SortCriteria" to "",
            ),
        )
        val entries = SonosXmlUtils.parseDidlLite(values["Result"].orEmpty())
        val total = values["TotalMatches"]?.toIntOrNull() ?: entries.size
        val items = entries.mapIndexed { offset, entry ->
            QueueItem(
                index = safeStart + offset,
                title = entry.title,
                artist = entry.creator,
                album = entry.album,
                albumArtUrl = UrlUtils.resolveSpeakerArtworkUrl(entry.albumArtUri, ip),
                durationSeconds = SonosXmlUtils.parseHhMmSs(entry.resDuration),
                uri = entry.resUri.orEmpty(),
                isCurrent = false,
            )
        }
        return QueueResponse(deviceId = objectId, total = total, items = items)
    }

    suspend fun deleteSonosPlaylist(ip: String, objectId: String) {
        call(
            ip = ip,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "DestroyObject",
            params = mapOf("ObjectID" to objectId),
        )
    }

    // AlarmClock
    suspend fun listAlarms(ip: String): List<SonosAlarm> {
        val values = call(
            ip = ip,
            controlPath = "/AlarmClock/Control",
            serviceType = "AlarmClock",
            action = "ListAlarms",
        )
        return SonosXmlUtils.parseAlarmList(values["CurrentAlarmList"].orEmpty())
    }

    suspend fun createAlarm(ip: String, alarm: SonosAlarm): String {
        val values = call(
            ip = ip,
            controlPath = "/AlarmClock/Control",
            serviceType = "AlarmClock",
            action = "CreateAlarm",
            params = mapOf(
                "StartLocalTime" to alarm.startLocalTime,
                "Duration" to alarm.duration,
                "Recurrence" to alarm.recurrence,
                "Enabled" to if (alarm.enabled) "1" else "0",
                "RoomUUID" to alarm.roomUuid,
                "ProgramURI" to alarm.programUri,
                "ProgramMetaData" to alarm.programMetaData,
                "PlayMode" to alarm.playMode,
                "Volume" to alarm.volume.coerceIn(0, 100).toString(),
                "IncludeLinkedZones" to if (alarm.includeLinkedZones) "1" else "0",
            ),
        )
        return values["AssignedID"].orEmpty()
    }

    suspend fun updateAlarm(ip: String, alarm: SonosAlarm) {
        call(
            ip = ip,
            controlPath = "/AlarmClock/Control",
            serviceType = "AlarmClock",
            action = "UpdateAlarm",
            params = mapOf(
                "ID" to alarm.id,
                "StartLocalTime" to alarm.startLocalTime,
                "Duration" to alarm.duration,
                "Recurrence" to alarm.recurrence,
                "Enabled" to if (alarm.enabled) "1" else "0",
                "RoomUUID" to alarm.roomUuid,
                "ProgramURI" to alarm.programUri,
                "ProgramMetaData" to alarm.programMetaData,
                "PlayMode" to alarm.playMode,
                "Volume" to alarm.volume.coerceIn(0, 100).toString(),
                "IncludeLinkedZones" to if (alarm.includeLinkedZones) "1" else "0",
            ),
        )
    }

    suspend fun destroyAlarm(ip: String, alarmId: String) {
        call(
            ip = ip,
            controlPath = "/AlarmClock/Control",
            serviceType = "AlarmClock",
            action = "DestroyAlarm",
            params = mapOf("ID" to alarmId),
        )
    }

    // Device Hardware Settings (LED, Touch/Button Lock) & Volume Ramp
    suspend fun getHardwareSettings(ip: String, deviceId: String): DeviceHardwareSettings {
        val ledOn = runCatching {
            val raw = call(
                ip = ip,
                controlPath = "/DeviceProperties/Control",
                serviceType = "DeviceProperties",
                action = "GetLEDState",
            )["CurrentLEDState"] ?: return@runCatching null
            raw.equals("On", ignoreCase = true)
        }.getOrNull()

        val buttonLockOn = runCatching {
            val raw = call(
                ip = ip,
                controlPath = "/DeviceProperties/Control",
                serviceType = "DeviceProperties",
                action = "GetButtonLockState",
            )["CurrentButtonLockState"] ?: return@runCatching null
            raw.equals("On", ignoreCase = true)
        }.getOrNull()

        return DeviceHardwareSettings(
            deviceId = deviceId,
            ledOn = ledOn,
            buttonLockOn = buttonLockOn,
            supportsLed = ledOn != null,
            supportsButtonLock = buttonLockOn != null,
        )
    }

    suspend fun setLedState(ip: String, enabled: Boolean) {
        call(
            ip = ip,
            controlPath = "/DeviceProperties/Control",
            serviceType = "DeviceProperties",
            action = "SetLEDState",
            params = mapOf("DesiredLEDState" to if (enabled) "On" else "Off"),
        )
    }

    suspend fun setButtonLockState(ip: String, locked: Boolean) {
        call(
            ip = ip,
            controlPath = "/DeviceProperties/Control",
            serviceType = "DeviceProperties",
            action = "SetButtonLockState",
            params = mapOf("DesiredButtonLockState" to if (locked) "On" else "Off"),
        )
    }

    suspend fun rampToVolume(
        ip: String,
        desiredVolume: Int,
        rampType: String = "SLEEP_TIMER_RAMP_TYPE",
    ) {
        call(
            ip = ip,
            controlPath = "/MediaRenderer/RenderingControl/Control",
            serviceType = "RenderingControl",
            action = "RampToVolume",
            params = mapOf(
                "InstanceID" to "0",
                "Channel" to "Master",
                "RampType" to rampType,
                "DesiredVolume" to desiredVolume.coerceIn(0, 100).toString(),
                "ResetVolumeAfter" to "0",
                "ProgramURI" to "",
            ),
        )
    }

    // Local Music Library (NAS / A:) & AudioIn (Line-In / TV)
    suspend fun browseLocalLibrary(
        ip: String,
        objectId: String = "A:",
        start: Int = 0,
        count: Int = 100,
    ): LocalLibraryResponse {
        val values = call(
            ip = ip,
            controlPath = "/MediaServer/ContentDirectory/Control",
            serviceType = "ContentDirectory",
            action = "Browse",
            params = mapOf(
                "ObjectID" to objectId,
                "BrowseFlag" to "BrowseDirectChildren",
                "Filter" to "dc:title,res,dc:creator,upnp:album,upnp:albumArtURI,upnp:class",
                "StartingIndex" to start.coerceAtLeast(0).toString(),
                "RequestedCount" to count.coerceIn(1, 500).toString(),
                "SortCriteria" to "",
            ),
        )
        val entries = SonosXmlUtils.parseDidlLite(values["Result"].orEmpty())
        val total = values["TotalMatches"]?.toIntOrNull() ?: entries.size
        val items = entries.map { entry ->
            val artist = entry.creator.takeIf { it.isNotBlank() }
            val album = entry.album.takeIf { it.isNotBlank() }
            val subtitle = listOfNotNull(artist, album)
                .joinToString(" • ")
                .takeIf { it.isNotBlank() }
            LocalLibraryItem(
                id = entry.id.ifBlank { entry.title },
                parentId = entry.parentId.ifBlank { objectId },
                title = entry.title,
                subtitle = subtitle,
                artist = artist,
                album = album,
                albumArtUrl = UrlUtils.resolveSpeakerArtworkUrl(entry.albumArtUri, ip),
                uri = entry.resUri,
                isContainer = entry.isContainer,
                durationSeconds = SonosXmlUtils.parseHhMmSs(entry.resDuration),
            )
        }
        return LocalLibraryResponse(objectId = objectId, total = total, items = items)
    }

    suspend fun hasLocalMusicLibrary(ip: String): Boolean {
        return runCatching {
            browseLocalLibrary(ip, "A:TRACKS", start = 0, count = 1).total > 0
        }.getOrDefault(false)
    }

    suspend fun getAudioInputInfo(ip: String, deviceId: String, roomName: String): AudioInputInfo? {
        return runCatching {
            val values = call(
                ip = ip,
                controlPath = "/AudioIn/Control",
                serviceType = "AudioIn",
                action = "GetAudioInputAttributes",
            )
            val inputName = values["CurrentName"]?.trim().orEmpty()
            if (inputName.isBlank()) {
                null
            } else {
                AudioInputInfo(
                    deviceId = deviceId,
                    roomName = roomName,
                    inputName = inputName,
                    icon = values["CurrentIcon"].orEmpty(),
                    streamUri = "x-rincon-stream:$deviceId",
                )
            }
        }.getOrNull()
    }

    // Full Device Status
    suspend fun getDeviceStatus(
        speakerIp: String,
        coordinatorIp: String,
        deviceId: String,
        roomName: String,
    ): DeviceStatus {
        val transport = call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "GetTransportInfo",
            mapOf("InstanceID" to "0"),
        )
        val position = call(
            coordinatorIp,
            "/MediaRenderer/AVTransport/Control",
            "AVTransport",
            "GetPositionInfo",
            mapOf("InstanceID" to "0"),
        )
        val settings = runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetTransportSettings",
                mapOf("InstanceID" to "0"),
            )
        }.getOrDefault(emptyMap())
        val crossfadeRaw = runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetCrossfadeMode",
                mapOf("InstanceID" to "0"),
            )["CrossfadeMode"]
        }.getOrNull()
        val sleepRaw = runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetRemainingSleepTimerDuration",
                mapOf("InstanceID" to "0"),
            )["RemainingSleepTimerDuration"]
        }.getOrNull()
        val actionsRaw = runCatching {
            call(
                coordinatorIp,
                "/MediaRenderer/AVTransport/Control",
                "AVTransport",
                "GetCurrentTransportActions",
                mapOf("InstanceID" to "0"),
            )["Actions"].orEmpty()
        }.getOrDefault("")

        val volume = getVolume(speakerIp)
        val mute = getMute(speakerIp)

        val (shuffle, repeat) = decodePlayMode(settings["PlayMode"])
        val sleepSec = SonosXmlUtils.parseHhMmSs(sleepRaw).takeIf { it > 0 }
        val durationSec = SonosXmlUtils.parseHhMmSs(position["TrackDuration"])
        val relPosSec = SonosXmlUtils.parseHhMmSs(position["RelTime"]).coerceAtMost(
            if (durationSec > 0) durationSec else Int.MAX_VALUE
        )
        val trackUri = position["TrackURI"]?.takeIf { it.isNotBlank() }
        val metaRaw = position["TrackMetaData"].orEmpty()
        val didl = SonosXmlUtils.parseDidlLite(metaRaw).firstOrNull()
        val trackNumber = position["Track"]?.toIntOrNull() ?: 0
        val canSeek = actionsRaw.contains("Seek", ignoreCase = true) && durationSec > 0

        val initialSource = detectSource(trackUri, metaRaw)
        val shouldFetchMediaInfo = initialSource == "radio" ||
            didl == null ||
            SonosXmlUtils.isRawStreamTitle(didl.title) ||
            didl.albumArtUri.isNullOrBlank()
        val mediaInfo = if (shouldFetchMediaInfo) getMediaInfo(coordinatorIp) else emptyMap()
        val mediaUri = mediaInfo["CurrentURI"]?.takeIf { it.isNotBlank() }
        val mediaMetaRaw = mediaInfo["CurrentURIMetaData"].orEmpty()
        val mediaDidl = SonosXmlUtils.parseDidlLite(mediaMetaRaw).firstOrNull()
        val effectiveSource = detectSource(trackUri ?: mediaUri, "$metaRaw $mediaMetaRaw")

        val currentTrack = if (didl != null || mediaDidl != null || trackUri != null) {
            val (title, artist, album) = resolveTrackDisplayMetadata(
                didl = didl,
                mediaDidl = mediaDidl,
                effectiveSource = effectiveSource,
            )
            TrackInfo(
                title = title,
                artist = artist,
                album = album,
                albumArtUrl = UrlUtils.resolveSpeakerArtworkUrl(
                    didl?.albumArtUri ?: mediaDidl?.albumArtUri,
                    coordinatorIp,
                ),
                durationSeconds = durationSec,
                positionSeconds = relPosSec,
                remainingSeconds = (durationSec - relPosSec).coerceAtLeast(0),
                queuePosition = trackNumber,
                source = effectiveSource,
                uri = trackUri ?: mediaUri,
                canSeek = canSeek,
            )
        } else {
            null
        }

        return DeviceStatus(
            deviceId = deviceId,
            roomName = roomName,
            online = true,
            transportState = transport["CurrentTransportState"] ?: "STOPPED",
            volume = volume,
            mute = mute,
            shuffle = shuffle,
            repeat = repeat,
            crossfade = crossfadeRaw == "1" || crossfadeRaw.equals("true", ignoreCase = true),
            sleepTimerSeconds = sleepSec,
            currentTrack = currentTrack,
            updatedAt = Instant.now().toString(),
        )
    }

    private fun executeRequest(request: Request, ip: String): String {
        val (code, body) = executeRequestWithCode(request, ip)
        if (code !in 200..299) {
            throw SonosApiException("UPNP_ERROR", "HTTP $code von $ip.", 502)
        }
        return body
    }

    private fun executeRequestWithCode(request: Request, ip: String): Pair<Int, String> {
        return try {
            client.newCall(request).execute().use { response ->
                response.code to response.body?.string().orEmpty()
            }
        } catch (io: IOException) {
            throw SonosApiException(
                code = "DEVICE_UNREACHABLE",
                message = "Lautsprecher $ip ist im WLAN nicht erreichbar.",
                httpStatus = 503,
                cause = io,
            )
        }
    }

    companion object {
        fun classifyFavorite(entry: DidlEntry, speakerIp: String): FavoriteItem {
            val resUri = entry.resUri?.takeIf { it.isNotBlank() }
            val mdEntry = entry.resMd?.let { SonosXmlUtils.parseDidlLite(it).firstOrNull() }
            val playable = resUri != null
            val kind = when {
                !playable -> "unplayable"
                isStreamUri(resUri!!) -> "stream"
                mdEntry?.isContainer == true ||
                    mdEntry?.upnpClass?.contains("container", ignoreCase = true) == true ||
                    mdEntry?.upnpClass?.contains("playlist", ignoreCase = true) == true ||
                    mdEntry?.upnpClass?.contains("album", ignoreCase = true) == true ||
                    resUri.startsWith("x-rincon-cpcontainer:", ignoreCase = true) -> "container"
                else -> "music_item"
            }
            val art = UrlUtils.resolveSpeakerArtworkUrl(
                entry.albumArtUri ?: mdEntry?.albumArtUri,
                speakerIp,
            )
            return FavoriteItem(
                id = entry.id.ifBlank { entry.title },
                source = "sonos",
                title = entry.title.ifBlank { "Sonos-Favorit" },
                subtitle = entry.creator.ifBlank {
                    when (kind) {
                        "stream" -> "Radio"
                        "container" -> "Playlist / Album"
                        "unplayable" -> "Nicht direkt abspielbar"
                        else -> null
                    }
                },
                kind = kind,
                uri = resUri,
                albumArtUrl = art,
                playable = playable,
                isQuickTile = false,
                meta = entry.resMd,
            )
        }

        fun isStreamUri(uri: String): Boolean {
            val lower = uri.lowercase(Locale.ROOT)
            return lower.startsWith("x-sonosapi-stream:") ||
                lower.startsWith("x-sonosapi-radio:") ||
                lower.startsWith("hls-radio:") ||
                lower.startsWith("x-rincon-mp3radio:") ||
                lower.startsWith("http://") ||
                lower.startsWith("https://") ||
                lower.startsWith("aac://")
        }

        fun encodePlayMode(shuffle: Boolean, repeat: String): String {
            return when (repeat.uppercase(Locale.ROOT)) {
                "ALL" -> if (shuffle) "SHUFFLE" else "REPEAT_ALL"
                "ONE" -> if (shuffle) "SHUFFLE_REPEAT_ONE" else "REPEAT_ONE"
                else -> if (shuffle) "SHUFFLE_NOREPEAT" else "NORMAL"
            }
        }

        fun decodePlayMode(mode: String?): Pair<Boolean, String> {
            return when (mode?.uppercase(Locale.ROOT)) {
                "REPEAT_ALL" -> false to "ALL"
                "REPEAT_ONE" -> false to "ONE"
                "SHUFFLE_NOREPEAT" -> true to "OFF"
                "SHUFFLE" -> true to "ALL"
                "SHUFFLE_REPEAT_ONE" -> true to "ONE"
                else -> false to "OFF"
            }
        }

        internal fun resolveTrackDisplayMetadata(
            didl: DidlEntry?,
            mediaDidl: DidlEntry?,
            effectiveSource: String,
        ): Triple<String, String, String> {
            val stationName = mediaDidl?.title?.trim()?.takeIf { !SonosXmlUtils.isRawStreamTitle(it) }
            val rawTrackTitle = didl?.title?.trim()?.takeIf { !SonosXmlUtils.isRawStreamTitle(it) }
            val isRadioLike = effectiveSource == "radio" || SonosXmlUtils.isRawStreamTitle(didl?.title)

            return if (isRadioLike) {
                val streamMeta = SonosXmlUtils.parseRadioStreamContent(didl?.streamContent)
                when {
                    streamMeta != null && !streamMeta.second.isNullOrBlank() -> Triple(
                        streamMeta.first,
                        streamMeta.second!!,
                        stationName.orEmpty(),
                    )
                    stationName != null -> Triple(
                        stationName,
                        streamMeta?.first
                            ?: didl?.creator?.trim()?.takeIf { it.isNotBlank() }
                            ?: "Live-Radio",
                        "",
                    )
                    else -> Triple(
                        streamMeta?.first ?: rawTrackTitle ?: "Live-Radio",
                        streamMeta?.second
                            ?: didl?.creator?.trim()?.takeIf { it.isNotBlank() }
                            ?: "Live-Radio",
                        "",
                    )
                }
            } else {
                Triple(
                    rawTrackTitle ?: stationName ?: "",
                    didl?.creator.orEmpty(),
                    didl?.album.orEmpty(),
                )
            }
        }

        fun detectSource(uri: String?, metadata: String?): String {
            val u = uri.orEmpty().lowercase(Locale.ROOT)
            val m = metadata.orEmpty().lowercase(Locale.ROOT)
            return when {
                u.contains("sid=201") || m.contains("sa_rincon51463_") || m.contains("amazon") -> "amazon"
                u.contains("sid=9") || u.contains("sid=12") || u.contains("spotify") || m.contains("spotify") -> "spotify"
                u.startsWith("x-sonosapi-stream:") || u.startsWith("x-sonosapi-radio:") ||
                    u.startsWith("x-rincon-mp3radio:") || u.startsWith("hls-radio:") ||
                    m.contains("sa_rincon65031_") || m.contains("tunein") -> "radio"
                u.startsWith("http://") || u.startsWith("https://") -> "radio"
                u.startsWith("x-rincon-queue:") -> "queue"
                else -> "sonos"
            }
        }
    }
}
