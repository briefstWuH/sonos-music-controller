package de.sonosmusiccontroller.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ApiErrorDetail(
    val code: String = "UNKNOWN",
    val message: String = "Unbekannter Fehler",
)

@Serializable
data class ApiErrorEnvelope(
    val error: ApiErrorDetail? = null,
    val detail: String? = null,
)

@Serializable
data class HealthResponse(
    val status: String = "unknown",
    val version: String = "",
    @SerialName("soco_version") val socoVersion: String = "",
    @SerialName("amazon_authenticated") val amazonAuthenticated: Boolean = false,
    @SerialName("devices_known") val devicesKnown: Int = 0,
    @SerialName("upnp_events_active") val upnpEventsActive: Boolean = false,
)

@Serializable
data class DeviceInfo(
    val id: String,
    val name: String,
    @SerialName("ip_address") val ipAddress: String = "",
    @SerialName("model_name") val modelName: String = "",
    @SerialName("model_number") val modelNumber: String = "",
    @SerialName("firmware_version") val firmwareVersion: String = "",
    @SerialName("display_version") val displayVersion: String = "",
    val online: Boolean = false,
    @SerialName("is_coordinator") val isCoordinator: Boolean = true,
    @SerialName("coordinator_id") val coordinatorId: String = "",
    val volume: Int = 0,
    val mute: Boolean = false,
    @SerialName("group_id") val groupId: String = "",
    @SerialName("group_members") val groupMembers: List<String> = emptyList(),
)

@Serializable
data class SpeakerGroup(
    val id: String,
    @SerialName("coordinator_id") val coordinatorId: String,
    @SerialName("coordinator_name") val coordinatorName: String = "",
    @SerialName("member_ids") val memberIds: List<String> = emptyList(),
    @SerialName("member_names") val memberNames: List<String> = emptyList(),
    val volume: Int = 0,
    val mute: Boolean = false,
)

@Serializable
data class DeviceListResponse(
    val devices: List<DeviceInfo> = emptyList(),
    val groups: List<SpeakerGroup> = emptyList(),
)

@Serializable
data class ManualDeviceRequest(
    @SerialName("ip_address") val ipAddress: String,
    @SerialName("room_name") val roomName: String? = null,
)

@Serializable
data class CreateGroupRequest(
    @SerialName("coordinator_id") val coordinatorId: String,
    @SerialName("member_ids") val memberIds: List<String>,
)

@Serializable
data class TrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    @SerialName("position_seconds") val positionSeconds: Int = 0,
    @SerialName("remaining_seconds") val remainingSeconds: Int = 0,
    @SerialName("queue_position") val queuePosition: Int = 0,
    val source: String = "",
    val uri: String? = null,
    @SerialName("can_seek") val canSeek: Boolean = false,
)

@Serializable
data class SoundSettings(
    @SerialName("device_id") val deviceId: String = "",
    val bass: Int? = null,
    val treble: Int? = null,
    val loudness: Boolean? = null,
    val balance: Int? = null,
    @SerialName("supports_bass") val supportsBass: Boolean = false,
    @SerialName("supports_treble") val supportsTreble: Boolean = false,
    @SerialName("supports_loudness") val supportsLoudness: Boolean = false,
    @SerialName("supports_balance") val supportsBalance: Boolean = false,
) {
    val supportsAny: Boolean
        get() = supportsBass || supportsTreble || supportsLoudness || supportsBalance
}

@Serializable
data class UpdateSoundRequest(
    val bass: Int? = null,
    val treble: Int? = null,
    val loudness: Boolean? = null,
    val balance: Int? = null,
)

@Serializable
data class DeviceStatus(
    @SerialName("device_id") val deviceId: String,
    @SerialName("room_name") val roomName: String = "",
    val online: Boolean = false,
    @SerialName("transport_state") val transportState: String = "STOPPED",
    val volume: Int = 0,
    val mute: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: String = "OFF",
    val crossfade: Boolean = false,
    @SerialName("sleep_timer_seconds") val sleepTimerSeconds: Int? = null,
    @SerialName("current_track") val currentTrack: TrackInfo? = null,
    val sound: SoundSettings? = null,
    @SerialName("updated_at") val updatedAt: String = "",
) {
    val isPlaying: Boolean
        get() = transportState.equals("PLAYING", ignoreCase = true) ||
            transportState.equals("TRANSITIONING", ignoreCase = true)
}

@Serializable
data class SeekRequest(
    @SerialName("position_seconds") val positionSeconds: Int,
)

@Serializable
data class VolumeRequest(
    val volume: Int? = null,
    val delta: Int? = null,
)

@Serializable
data class MuteRequest(
    val mute: Boolean,
)

@Serializable
data class ModeRequest(
    val shuffle: Boolean? = null,
    val repeat: String? = null,
    val crossfade: Boolean? = null,
)

@Serializable
data class SleepTimerRequest(
    val seconds: Int? = null,
)

@Serializable
data class QueueItem(
    val index: Int,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    val uri: String = "",
    @SerialName("is_current") val isCurrent: Boolean = false,
)

@Serializable
data class QueueResponse(
    @SerialName("device_id") val deviceId: String = "",
    val total: Int = 0,
    val items: List<QueueItem> = emptyList(),
)

@Serializable
data class AddQueueRequest(
    val uri: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    val meta: String? = null,
    @SerialName("play_next") val playNext: Boolean? = null,
    val position: Int? = null,
)

@Serializable
data class QueueMutationResponse(
    val ok: Boolean = true,
    @SerialName("device_id") val deviceId: String? = null,
    @SerialName("queue_position") val queuePosition: Int? = null,
    val position: Int? = null,
    val total: Int? = null,
    val message: String? = null,
    val items: List<QueueItem> = emptyList(),
)

@Serializable
data class QueuePlayRequest(
    val index: Int,
)

@Serializable
data class QueueReorderRequest(
    @SerialName("from_index") val fromIndex: Int,
    @SerialName("to_index") val toIndex: Int,
)

@Serializable
data class SaveQueueRequest(
    val title: String,
)

@Serializable
data class SaveQueueResponse(
    val ok: Boolean = true,
    @SerialName("saved_as") val savedAs: String = "local_playlist",
    val title: String = "",
    val id: String = "",
)

@Serializable
data class AmazonAuthStatus(
    val authenticated: Boolean = false,
    val pending: Boolean = false,
    @SerialName("reg_url") val regUrl: String? = null,
    @SerialName("link_code") val linkCode: String? = null,
    @SerialName("service_id") val serviceId: String = "",
    @SerialName("last_checked_at") val lastCheckedAt: String? = null,
    val message: String? = null,
)

@Serializable
data class AmazonAuthBeginResponse(
    @SerialName("reg_url") val regUrl: String,
    @SerialName("link_code") val linkCode: String? = null,
    val message: String = "",
)

@Serializable
data class MusicServiceInfo(
    val name: String,
    @SerialName("service_id") val serviceId: String,
    @SerialName("auth_type") val authType: String = "",
    val connected: Boolean = false,
    @SerialName("search_categories") val searchCategories: List<String> = emptyList(),
)

@Serializable
data class MusicServicesResponse(
    val services: List<MusicServiceInfo> = emptyList(),
)

@Serializable
data class MusicItem(
    val id: String,
    @SerialName("item_type") val itemType: String = "track",
    val title: String,
    val subtitle: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("duration_seconds") val durationSeconds: Int? = null,
    @SerialName("can_play") val canPlay: Boolean = true,
    @SerialName("can_enumerate") val canEnumerate: Boolean = false,
    val service: String = "amazon",
)

@Serializable
data class MusicListResponse(
    val service: String = "amazon",
    val category: String? = null,
    val query: String? = null,
    val index: Int = 0,
    @SerialName("total_returned") val totalReturned: Int = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
    val items: List<MusicItem> = emptyList(),
)

@Serializable
data class PlayMusicRequest(
    @SerialName("device_id") val deviceId: String,
    val service: String,
    @SerialName("item_id") val itemId: String,
    @SerialName("item_type") val itemType: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    val action: String = "play_now",
    val shuffle: Boolean = false,
)

@Serializable
data class FavoriteItem(
    val id: String,
    val source: String = "custom",
    val title: String,
    val subtitle: String? = null,
    val kind: String = "music_item",
    val uri: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    val playable: Boolean = true,
    @SerialName("is_quick_tile") val isQuickTile: Boolean = false,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("item_type") val itemType: String? = null,
    val service: String? = null,
    val meta: String? = null,
)

@Serializable
data class FavoritesResponse(
    @SerialName("sonos_favorites") val sonosFavorites: List<FavoriteItem> = emptyList(),
    @SerialName("custom_favorites") val customFavorites: List<FavoriteItem> = emptyList(),
)

@Serializable
data class CreateFavoriteRequest(
    val title: String,
    val subtitle: String? = null,
    val kind: String = "music_item",
    val uri: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("is_quick_tile") val isQuickTile: Boolean = false,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("item_type") val itemType: String? = null,
    val service: String? = null,
    val meta: String? = null,
)

@Serializable
data class UpdateFavoriteRequest(
    val title: String? = null,
    val subtitle: String? = null,
    val kind: String? = null,
    val uri: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("is_quick_tile") val isQuickTile: Boolean? = null,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("item_type") val itemType: String? = null,
    val service: String? = null,
    val meta: String? = null,
)

@Serializable
data class PlayFavoriteRequest(
    @SerialName("device_id") val deviceId: String,
    @SerialName("favorite_id") val favoriteId: String,
    val source: String = "custom",
)

@Serializable
data class RecentPlayItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val kind: String = "music_item",
    val service: String? = null,
    @SerialName("item_id") val itemId: String? = null,
    @SerialName("item_type") val itemType: String? = null,
    val uri: String? = null,
    @SerialName("album_art_url") val albumArtUrl: String? = null,
    @SerialName("played_at") val playedAt: String = "",
)

@Serializable
data class RecentPlaysResponse(
    val items: List<RecentPlayItem> = emptyList(),
)

@Serializable
data class RadioStation(
    val id: String,
    val name: String,
    @SerialName("stream_url") val streamUrl: String,
    @SerialName("logo_url") val logoUrl: String? = null,
    val genre: String? = null,
    val source: String = "custom",
    @SerialName("last_ok") val lastOk: Boolean? = null,
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("content_type") val contentType: String? = null,
)

@Serializable
data class RadioListResponse(
    val stations: List<RadioStation> = emptyList(),
)

@Serializable
data class CreateRadioRequest(
    val name: String,
    @SerialName("stream_url") val streamUrl: String,
    @SerialName("logo_url") val logoUrl: String? = null,
    val genre: String? = null,
    @SerialName("validate_stream") val validateStream: Boolean = true,
)

@Serializable
data class UpdateRadioRequest(
    val name: String? = null,
    @SerialName("stream_url") val streamUrl: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
    val genre: String? = null,
)

@Serializable
data class ValidateRadioRequest(
    @SerialName("stream_url") val streamUrl: String,
)

@Serializable
data class ValidateRadioResponse(
    val valid: Boolean = false,
    @SerialName("content_type") val contentType: String? = null,
    @SerialName("status_code") val statusCode: Int? = null,
    val error: String? = null,
)

@Serializable
data class PlayRadioRequest(
    @SerialName("device_id") val deviceId: String,
    @SerialName("station_id") val stationId: String? = null,
    @SerialName("stream_url") val streamUrl: String? = null,
    val name: String? = null,
)

@Serializable
data class ImportSonosRadioResponse(
    val imported: Int = 0,
    val skipped: Int = 0,
    val stations: List<RadioStation> = emptyList(),
)

@Serializable
data class LocalTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    @SerialName("duration_seconds") val durationSeconds: Int = 0,
    val format: String = "",
    @SerialName("size_bytes") val sizeBytes: Long = 0,
    @SerialName("has_cover") val hasCover: Boolean = false,
    @SerialName("cover_url") val coverUrl: String? = null,
)

@Serializable
data class LocalMediaResponse(
    val enabled: Boolean = false,
    @SerialName("media_dir") val mediaDir: String = "",
    val total: Int = 0,
    val tracks: List<LocalTrack> = emptyList(),
)

@Serializable
data class LocalMediaScanResponse(
    val scanned: Int = 0,
    val tracks: Int = 0,
)

@Serializable
data class PlayLocalMediaRequest(
    @SerialName("device_id") val deviceId: String,
    @SerialName("track_id") val trackId: String,
    val action: String = "play_now",
)

@Serializable
data class PlayResult(
    val ok: Boolean = true,
    @SerialName("device_id") val deviceId: String = "",
    val message: String = "",
    val status: DeviceStatus? = null,
)

@Serializable
data class OkResponse(
    val ok: Boolean = true,
    val message: String? = null,
)
