"""Pydantic models matching docs/api-contract.md exactly."""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field

RepeatMode = Literal["OFF", "ALL", "ONE"]
MusicAction = Literal["play_now", "play_next", "add_to_queue"]
MusicItemType = Literal[
    "track", "album", "playlist", "artist", "podcast", "episode", "container", "stream"
]
FavoriteSource = Literal["sonos", "custom"]
FavoriteKind = Literal[
    "stream", "container", "track", "album", "playlist", "radio", "local", "other"
]


class OkResponse(BaseModel):
    ok: bool = True
    message: str | None = None


class HealthResponse(BaseModel):
    status: str = "ok"
    version: str
    soco_version: str
    amazon_authenticated: bool
    devices_known: int
    upnp_events_active: bool


class DeviceInfo(BaseModel):
    id: str
    name: str
    ip_address: str
    model_name: str = ""
    model_number: str = ""
    firmware_version: str = ""
    display_version: str = ""
    online: bool = False
    is_coordinator: bool = True
    coordinator_id: str = ""
    volume: int = 0
    mute: bool = False
    group_id: str = ""
    group_members: list[str] = Field(default_factory=list)


class SpeakerGroup(BaseModel):
    id: str
    coordinator_id: str
    coordinator_name: str
    member_ids: list[str] = Field(default_factory=list)
    member_names: list[str] = Field(default_factory=list)
    volume: int = 0
    mute: bool = False


class DeviceListResponse(BaseModel):
    devices: list[DeviceInfo] = Field(default_factory=list)
    groups: list[SpeakerGroup] = Field(default_factory=list)


class ManualDeviceRequest(BaseModel):
    ip_address: str
    room_name: str | None = Field(default=None, max_length=120)


class TrackInfo(BaseModel):
    title: str = ""
    artist: str = ""
    album: str = ""
    album_art_url: str | None = None
    duration_seconds: int = 0
    position_seconds: int = 0
    remaining_seconds: int = 0
    queue_position: int | None = None
    source: str = "UNKNOWN"
    uri: str | None = None
    can_seek: bool = False


class SoundSettings(BaseModel):
    device_id: str
    bass: int | None = None
    treble: int | None = None
    loudness: bool | None = None
    balance: int | None = None
    supports_bass: bool = False
    supports_treble: bool = False
    supports_loudness: bool = False
    supports_balance: bool = False


class SoundUpdateRequest(BaseModel):
    bass: int | None = Field(default=None, ge=-10, le=10)
    treble: int | None = Field(default=None, ge=-10, le=10)
    loudness: bool | None = None
    balance: int | None = Field(default=None, ge=-100, le=100)


class DeviceStatus(BaseModel):
    device_id: str
    room_name: str
    online: bool
    transport_state: str
    volume: int = 0
    mute: bool = False
    shuffle: bool = False
    repeat: RepeatMode = "OFF"
    crossfade: bool = False
    sleep_timer_seconds: int | None = None
    current_track: TrackInfo | None = None
    sound: SoundSettings | None = None
    updated_at: str


class CreateGroupRequest(BaseModel):
    coordinator_id: str
    member_ids: list[str] = Field(default_factory=list)


class GroupVolumeRequest(BaseModel):
    volume: int = Field(ge=0, le=100)


class MuteRequest(BaseModel):
    mute: bool


class VolumeRequest(BaseModel):
    volume: int | None = Field(default=None, ge=0, le=100)
    delta: int | None = Field(default=None, ge=-20, le=20)


class SeekRequest(BaseModel):
    position_seconds: int = Field(ge=0)


class ModeRequest(BaseModel):
    shuffle: bool | None = None
    repeat: RepeatMode | None = None
    crossfade: bool | None = None


class SleepTimerRequest(BaseModel):
    seconds: int | None = Field(default=None, ge=0, le=86400)


class QueueItem(BaseModel):
    index: int
    title: str = ""
    artist: str = ""
    album: str = ""
    album_art_url: str | None = None
    duration_seconds: int = 0
    uri: str | None = None
    is_current: bool = False


class QueueResponse(BaseModel):
    device_id: str
    total: int
    items: list[QueueItem] = Field(default_factory=list)


class QueueAddRequest(BaseModel):
    uri: str
    title: str = Field(min_length=1, max_length=300)
    artist: str | None = None
    album: str | None = None
    album_art_url: str | None = None
    meta: str | None = None
    play_next: bool = False
    position: int | None = Field(default=None, ge=0)


class QueueMutationResponse(BaseModel):
    ok: bool = True
    device_id: str
    position: int
    total: int
    message: str = "Zur Warteschlange hinzugefügt."


class QueuePlayRequest(BaseModel):
    index: int = Field(ge=0)


class QueueReorderRequest(BaseModel):
    from_index: int = Field(ge=0)
    to_index: int = Field(ge=0)


class QueueSaveRequest(BaseModel):
    title: str = Field(min_length=1, max_length=120)


class QueueSaveResponse(BaseModel):
    ok: bool = True
    saved_as: Literal["sonos_playlist", "local_playlist"]
    title: str
    id: str


class AmazonAuthStatus(BaseModel):
    authenticated: bool
    pending: bool
    reg_url: str | None = None
    link_code: str | None = None
    service_id: str = "201"
    last_checked_at: str | None = None
    message: str | None = None


class AmazonAuthBeginResponse(BaseModel):
    reg_url: str
    link_code: str | None = None
    message: str


class MusicServiceInfo(BaseModel):
    name: str
    service_id: str
    auth_type: str
    connected: bool
    search_categories: list[str] = Field(default_factory=list)


class MusicServicesResponse(BaseModel):
    services: list[MusicServiceInfo] = Field(default_factory=list)


class MusicItem(BaseModel):
    id: str
    item_type: str
    title: str
    subtitle: str | None = None
    artist: str | None = None
    album: str | None = None
    album_art_url: str | None = None
    duration_seconds: int | None = None
    can_play: bool = False
    can_enumerate: bool = False
    service: str = "amazon"


class MusicListResponse(BaseModel):
    service: str = "amazon"
    category: str | None = None
    query: str | None = None
    index: int = 0
    total_returned: int = 0
    has_more: bool = False
    items: list[MusicItem] = Field(default_factory=list)


class MusicPlayRequest(BaseModel):
    device_id: str
    service: str = "amazon"
    item_id: str
    item_type: MusicItemType
    title: str = Field(min_length=1, max_length=300)
    artist: str | None = None
    album: str | None = None
    album_art_url: str | None = None
    action: MusicAction = "play_now"
    shuffle: bool = False


class PlayResult(BaseModel):
    ok: bool = True
    device_id: str
    message: str
    status: DeviceStatus | None = None


class FavoriteItem(BaseModel):
    id: str
    source: FavoriteSource
    title: str
    subtitle: str | None = None
    kind: str
    uri: str | None = None
    album_art_url: str | None = None
    playable: bool = True
    is_quick_tile: bool = False
    item_id: str | None = None
    item_type: str | None = None
    service: str | None = None
    meta: str | None = None


class FavoritesResponse(BaseModel):
    sonos_favorites: list[FavoriteItem] = Field(default_factory=list)
    custom_favorites: list[FavoriteItem] = Field(default_factory=list)


class CreateFavoriteRequest(BaseModel):
    title: str = Field(min_length=1, max_length=200)
    subtitle: str | None = None
    kind: str = "stream"
    uri: str | None = None
    album_art_url: str | None = None
    playable: bool = True
    is_quick_tile: bool = False
    item_id: str | None = None
    item_type: str | None = None
    service: str | None = None
    meta: str | None = None


class UpdateFavoriteRequest(BaseModel):
    title: str | None = Field(default=None, min_length=1, max_length=200)
    subtitle: str | None = None
    kind: str | None = None
    uri: str | None = None
    album_art_url: str | None = None
    playable: bool | None = None
    is_quick_tile: bool | None = None
    item_id: str | None = None
    item_type: str | None = None
    service: str | None = None
    meta: str | None = None


class PlayFavoriteRequest(BaseModel):
    device_id: str
    favorite_id: str
    source: FavoriteSource = "sonos"


class RecentPlayItem(BaseModel):
    id: str
    title: str
    subtitle: str | None = None
    kind: str
    service: str | None = None
    item_id: str | None = None
    item_type: str | None = None
    uri: str | None = None
    album_art_url: str | None = None
    played_at: str


class RecentPlaysResponse(BaseModel):
    items: list[RecentPlayItem] = Field(default_factory=list)


class RadioStation(BaseModel):
    id: str
    name: str
    stream_url: str
    logo_url: str | None = None
    genre: str | None = None
    source: str = "custom"
    last_ok: bool | None = None
    last_error: str | None = None
    content_type: str | None = None


class RadioListResponse(BaseModel):
    stations: list[RadioStation] = Field(default_factory=list)


class CreateRadioRequest(BaseModel):
    name: str = Field(min_length=1, max_length=200)
    stream_url: str
    logo_url: str | None = None
    genre: str | None = Field(default=None, max_length=100)
    validate_stream: bool = False


class UpdateRadioRequest(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=200)
    stream_url: str | None = None
    logo_url: str | None = None
    genre: str | None = Field(default=None, max_length=100)


class RadioValidateRequest(BaseModel):
    stream_url: str


class RadioValidateResponse(BaseModel):
    valid: bool
    content_type: str | None = None
    status_code: int | None = None
    error: str | None = None


class RadioPlayRequest(BaseModel):
    device_id: str
    station_id: str | None = None
    stream_url: str | None = None
    name: str | None = None


class RadioImportResponse(BaseModel):
    imported: int
    skipped: int
    stations: list[RadioStation] = Field(default_factory=list)


class LocalTrack(BaseModel):
    id: str
    title: str
    artist: str = ""
    album: str = ""
    duration_seconds: int = 0
    format: str
    size_bytes: int
    has_cover: bool = False
    cover_url: str | None = None


class LocalMediaListResponse(BaseModel):
    enabled: bool
    media_dir: str
    total: int
    tracks: list[LocalTrack] = Field(default_factory=list)


class LocalMediaScanResponse(BaseModel):
    scanned: int
    tracks: int


class LocalMediaPlayRequest(BaseModel):
    device_id: str
    track_id: str
    action: MusicAction = "play_now"
