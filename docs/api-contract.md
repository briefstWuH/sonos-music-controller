# API Contract – Sonos Music Controller (v1)

Base URL: `/api/v1` (plus `/downloads/sonos-music-controller.apk`).

## Authentication & Errors
- **Public endpoint:** `GET /api/v1/health`
- **All other `/api/v1/*` and `/downloads/*` endpoints** require either:
  - Header `Authorization: Bearer <SONOS_API_TOKEN>`, OR
  - Header `X-API-Key: <SONOS_API_TOKEN>`, OR
  - Query parameter `?token=<SONOS_API_TOKEN>` (for WebSocket `/api/v1/events`, artwork proxy `<img/Coil>`, and direct browser APK downloads).
- **Local media streaming** `GET /api/v1/local-media/stream/{track_id}?exp=<unix>&sig=<hmac>` uses HMAC-SHA256 signature verification so the Sonos speaker can fetch streams without holding the master API token.
- **Error envelope:**
  ```json
  { "error": { "code": "AMAZON_AUTH_REQUIRED", "message": "Bitte melde dich bei Amazon Music an." } }
  ```
  Common codes: `UNAUTHORIZED` (401), `AMAZON_AUTH_REQUIRED` (401), `NOT_FOUND` (404), `DEVICE_UNREACHABLE` (503), `VALIDATION_ERROR` (422), `INVALID_STREAM_URL` (400), `UPNP_ERROR` (502), `RATE_LIMITED` (429), `NOT_SUPPORTED` (400).

## REST Endpoints

### Health
- `GET /api/v1/health` → `{ "status": "ok", "version": "1.0.0", "soco_version": "0.33.2", "amazon_authenticated": bool, "devices_known": int, "upnp_events_active": bool }`

### Devices & Groups
- `GET /api/v1/devices` → `DeviceListResponse { devices: DeviceInfo[], groups: SpeakerGroup[] }`
- `POST /api/v1/devices/discover` → discovers via SSDP, merges manual IPs, returns `DeviceListResponse`
- `POST /api/v1/devices/manual` body `{ "ip_address": "192.168.1.50", "room_name": "optional" }` → `DeviceInfo`
- `DELETE /api/v1/devices/manual/{device_id}` → `OkResponse`
- `GET /api/v1/devices/{id}/status` → `DeviceStatus`
- `GET /api/v1/devices/{id}/sound` → `SoundSettings`
- `PUT /api/v1/devices/{id}/sound` body `{ "bass"?: -10..10, "treble"?: -10..10, "loudness"?: bool, "balance"?: -100..100 }` → `SoundSettings`
- `POST /api/v1/groups` body `{ "coordinator_id": str, "member_ids": str[] }` → `SpeakerGroup`
- `POST /api/v1/groups/{coordinator_id}/members/{device_id}/remove` → `OkResponse`
- `PUT /api/v1/groups/{coordinator_id}/volume` body `{ "volume": 0..100 }` → `OkResponse`
- `PUT /api/v1/groups/{coordinator_id}/mute` body `{ "mute": bool }` → `OkResponse`

### Playback Control
- `POST /api/v1/devices/{id}/play` → `DeviceStatus`
- `POST /api/v1/devices/{id}/pause` → `DeviceStatus`
- `POST /api/v1/devices/{id}/stop` → `DeviceStatus`
- `POST /api/v1/devices/{id}/next` → `DeviceStatus`
- `POST /api/v1/devices/{id}/previous` → `DeviceStatus`
- `POST /api/v1/devices/{id}/seek` body `{ "position_seconds": int }` → `DeviceStatus`
- `PUT /api/v1/devices/{id}/volume` body `{ "volume"?: 0..100, "delta"?: -20..20 }` → `DeviceStatus`
- `PUT /api/v1/devices/{id}/mute` body `{ "mute": bool }` → `DeviceStatus`
- `PUT /api/v1/devices/{id}/mode` body `{ "shuffle"?: bool, "repeat"?: "OFF"|"ALL"|"ONE", "crossfade"?: bool }` → `DeviceStatus`
- `PUT /api/v1/devices/{id}/sleep-timer` body `{ "seconds": int | null }` → `DeviceStatus`

### Queue
- `GET /api/v1/devices/{id}/queue?start=0&count=100` → `QueueResponse { device_id, total, items: QueueItem[] }`
- `POST /api/v1/devices/{id}/queue` body `{ "uri": str, "title": str, "artist"?: str, "album"?: str, "album_art_url"?: str, "meta"?: str, "play_next"?: bool, "position"?: int }` → `QueueMutationResponse`
- `POST /api/v1/devices/{id}/queue/play` body `{ "index": int }` → `DeviceStatus`
- `POST /api/v1/devices/{id}/queue/reorder` body `{ "from_index": int, "to_index": int }` → `QueueResponse`
- `DELETE /api/v1/devices/{id}/queue/{index}` → `QueueResponse`
- `DELETE /api/v1/devices/{id}/queue` → `OkResponse`
- `POST /api/v1/devices/{id}/queue/save` body `{ "title": str }` → `{ "ok": true, "saved_as": "sonos_playlist"|"local_playlist", "title": str, "id": str }`

### Amazon Music Auth
- `GET /api/v1/auth/amazon/status` → `AmazonAuthStatus { authenticated: bool, pending: bool, reg_url?: str, link_code?: str, service_id: str, last_checked_at?: str, message?: str }`
- `POST /api/v1/auth/amazon/begin` → `AmazonAuthBeginResponse { reg_url: str, link_code?: str, message: str }`
- `POST /api/v1/auth/amazon/complete` → `AmazonAuthStatus`
- `POST /api/v1/auth/amazon/logout` → `OkResponse`

### Music Services, Search, Browse & Playback
- `GET /api/v1/music/services` → `{ services: [{ name, service_id, auth_type, connected, search_categories: str[] }] }`
- `GET /api/v1/music/search?q=<term>&category=<cat>&index=0&count=30&service=amazon` → `MusicListResponse { service, category, query, index, total_returned, has_more, items: MusicItem[] }`
- `GET /api/v1/music/browse?item_id=root&index=0&count=50&service=amazon` → `MusicListResponse`
- `POST /api/v1/music/play` body:
  ```json
  {
    "device_id": "RINCON_...",
    "service": "amazon",
    "item_id": "catalog:playlist:asin:B01M8Q0IC9",
    "item_type": "playlist",
    "title": "Deutsche Weihnachtslieder",
    "artist": null,
    "album": null,
    "album_art_url": null,
    "action": "play_now",
    "shuffle": false
  }
  ```
  (`action`: `"play_now"` | `"play_next"` | `"add_to_queue"`; `item_type`: `"track"` | `"album"` | `"playlist"` | `"artist"` | `"podcast"` | `"episode"` | `"container"` | `"stream"`)
  → `PlayResult { ok: bool, device_id: str, message: str, status?: DeviceStatus }`

### Favorites & Recent Plays
- `GET /api/v1/favorites` → `FavoritesResponse { sonos_favorites: FavoriteItem[], custom_favorites: FavoriteItem[] }`
- `POST /api/v1/favorites` body `CreateFavoriteRequest` → `FavoriteItem`
- `PUT /api/v1/favorites/{fav_id}` body `UpdateFavoriteRequest` → `FavoriteItem`
- `DELETE /api/v1/favorites/{fav_id}` → `OkResponse`
- `POST /api/v1/favorites/play` body `{ "device_id": str, "favorite_id": str, "source": "sonos"|"custom" }` → `PlayResult`
- `GET /api/v1/recent?limit=20` → `{ items: RecentPlayItem[] }`

### Internet Radio
- `GET /api/v1/radio` → `{ stations: RadioStation[] }`
- `POST /api/v1/radio` body `{ "name": str, "stream_url": str, "logo_url"?: str, "genre"?: str, "validate_stream"?: bool }` → `RadioStation`
- `PUT /api/v1/radio/{station_id}` → `RadioStation`
- `DELETE /api/v1/radio/{station_id}` → `OkResponse`
- `POST /api/v1/radio/validate` body `{ "stream_url": str }` → `{ valid: bool, content_type?: str, status_code?: int, error?: str }`
- `POST /api/v1/radio/play` body `{ "device_id": str, "station_id"?: str, "stream_url"?: str, "name"?: str }` → `PlayResult`
- `POST /api/v1/radio/import-sonos` → `{ imported: int, skipped: int, stations: RadioStation[] }`

### Local Media
- `GET /api/v1/local-media?q=&index=0&count=100` → `{ enabled: bool, media_dir: str, total: int, tracks: LocalTrack[] }`
- `POST /api/v1/local-media/scan` → `{ scanned: int, tracks: int }`
- `POST /api/v1/local-media/play` body `{ "device_id": str, "track_id": str, "action": "play_now"|"play_next"|"add_to_queue" }` → `PlayResult`
- `GET /api/v1/local-media/cover/{track_id}` → image bytes (authenticated)
- `GET /api/v1/local-media/stream/{track_id}?exp=<unix>&sig=<hmac>` → audio stream with Range support (HMAC-signed)

### Artwork Proxy & APK Download
- `GET /api/v1/artwork?url=<encoded_http_url>` → streams cover image from allowlisted Sonos speaker LAN IPs (`:1400/getaa...`) or public HTTPS image hosts (`m.media-amazon.com`, `ssl-images-amazon.com`, `images-na.ssl-images-amazon.com`, `cdn-profiles.tunein.com`, `i.scdn.co`, etc.) while blocking SSRF to loopback/metadata/arbitrary internal hosts!
- `GET /downloads/sonos-music-controller.apk` → authenticated APK download (`application/vnd.android.package-archive`, `X-APK-SHA256` header)

## Core JSON Models (exact field names shared by Backend & Android)

- `DeviceInfo`: `{ id, name, ip_address, model_name, model_number, firmware_version, display_version, online, is_coordinator, coordinator_id, volume, mute, group_id, group_members: string[] }`
- `SpeakerGroup`: `{ id, coordinator_id, coordinator_name, member_ids: string[], member_names: string[], volume, mute }`
- `TrackInfo`: `{ title, artist, album, album_art_url, duration_seconds, position_seconds, remaining_seconds, queue_position, source, uri, can_seek }`
- `SoundSettings`: `{ device_id, bass?: int, treble?: int, loudness?: bool, balance?: int, supports_bass: bool, supports_treble: bool, supports_loudness: bool, supports_balance: bool }`
- `DeviceStatus`: `{ device_id, room_name, online, transport_state, volume, mute, shuffle, repeat, crossfade, sleep_timer_seconds?: int, current_track?: TrackInfo, sound?: SoundSettings, updated_at: string }`
- `QueueItem`: `{ index, title, artist, album, album_art_url, duration_seconds, uri, is_current }`
- `MusicItem`: `{ id, item_type, title, subtitle?, artist?, album?, album_art_url?, duration_seconds?, can_play, can_enumerate, service }`
- `FavoriteItem`: `{ id, source, title, subtitle?, kind, uri?, album_art_url?, playable, is_quick_tile, item_id?, item_type?, service?, meta? }`
- `RecentPlayItem`: `{ id, title, subtitle?, kind, service?, item_id?, item_type?, uri?, album_art_url?, played_at }`
- `RadioStation`: `{ id, name, stream_url, logo_url?, genre?, source, last_ok?: bool, last_error?, content_type? }`
- `LocalTrack`: `{ id, title, artist, album, duration_seconds, format, size_bytes, has_cover, cover_url? }`
- `PlayResult`: `{ ok, device_id, message, status?: DeviceStatus }`
- `OkResponse`: `{ ok, message? }`

## WebSocket `WS /api/v1/events?token=<SONOS_API_TOKEN>`
Server sends JSON frames:
- `{ "type": "status_update", "device_id": "RINCON_...", "data": <DeviceStatus> }`
- `{ "type": "devices_update", "data": <DeviceListResponse> }`
- `{ "type": "queue_update", "device_id": "RINCON_...", "data": <QueueResponse> }`
- `{ "type": "ping", "ts": 1735000000 }`
Client may send `{ "type": "subscribe", "device_id": "RINCON_..." }` or `{ "type": "ping" }`.
