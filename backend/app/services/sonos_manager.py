"""Async wrapper around SoCo 0.33.2 managing speakers, groups, playback, queue, and favorites."""

from __future__ import annotations

import asyncio
import logging
import re
import threading
from collections.abc import Callable
from datetime import UTC, datetime
from typing import Any
from urllib.parse import urlsplit

import soco
from soco import SoCo
from soco.data_structures import (
    DidlMusicTrack,
    DidlPlaylistContainer,
    DidlResource,
    to_didl_string,
)
from soco.exceptions import SoCoException, SoCoUPnPException

from app.config import Settings
from app.db import Database
from app.errors import ApiError
from app.models import (
    DeviceInfo,
    DeviceListResponse,
    DeviceStatus,
    FavoriteItem,
    PlayResult,
    QueueItem,
    QueueMutationResponse,
    QueueResponse,
    QueueSaveResponse,
    RepeatMode,
    SoundSettings,
    SpeakerGroup,
    TrackInfo,
)
from app.security import make_speaker_artwork_url, validate_ip_address, wrap_artwork_url

logger = logging.getLogger(__name__)

_SID_RE = re.compile(r"[?&]sid=(\d+)")


def _utc_now_iso() -> str:
    return datetime.now(UTC).isoformat()


def tuple_to_balance(balance_tuple: tuple[int, int] | list[int]) -> int:
    """Convert SoCo (LF, RF) 0..100 tuple into -100 (left) .. 0 (center) .. +100 (right)."""
    lf, rf = int(balance_tuple[0]), int(balance_tuple[1])
    return max(-100, min(100, rf - lf))


def balance_to_tuple(balance: int) -> tuple[int, int]:
    """Convert -100..+100 balance value into SoCo (LF, RF) 0..100 tuple."""
    clamped = max(-100, min(100, int(balance)))
    if clamped < 0:
        return (100, 100 + clamped)
    return (100 - clamped, 100)


def parse_time_to_seconds(value: str | None) -> int:
    """Parse Sonos HH:MM:SS or MM:SS duration/position strings into integer seconds."""
    if not value or value in {"NOT_IMPLEMENTED", "0:00:00"}:
        return 0
    parts = str(value).strip().split(":")
    try:
        nums = [int(p) for p in parts]
    except ValueError:
        return 0
    if len(nums) == 3:
        return max(0, nums[0] * 3600 + nums[1] * 60 + nums[2])
    if len(nums) == 2:
        return max(0, nums[0] * 60 + nums[1])
    if len(nums) == 1:
        return max(0, nums[0])
    return 0


def format_seconds_to_time(seconds: int) -> str:
    """Format seconds as H:MM:SS for SoCo seek()."""
    total = max(0, int(seconds))
    hours, rem = divmod(total, 3600)
    minutes, secs = divmod(rem, 60)
    return f"{hours}:{minutes:02d}:{secs:02d}"


def detect_source(uri: str | None) -> str:
    """Classify playback source from Sonos transport/track URI."""
    if not uri:
        return "UNKNOWN"
    lower = uri.lower()
    if "/api/v1/local-media/stream/" in lower or lower.startswith(("x-file-cifs:", "file://")):
        return "LOCAL"
    if "sid=201" in lower or "amazonmusic" in lower or "sa_rincon51463" in lower:
        return "AMAZON_MUSIC"
    if any(tok in lower for tok in ("sid=2", "sid=9", "sid=12", "spotify")):
        if "sid=201" not in lower:
            return "SPOTIFY"
    if "sid=303" in lower or "tunein" in lower or lower.startswith("x-sonosapi-stream:"):
        return "TUNEIN"
    if lower.startswith(("x-rincon-mp3radio:", "x-sonosapi-radio:", "hls-radio:")):
        return "RADIO"
    if lower.startswith("x-rincon-queue:"):
        return "QUEUE"
    if lower.startswith(("http://", "https://")):
        return "RADIO"
    return "UNKNOWN"


def play_mode_to_flags(mode: str | None) -> tuple[bool, RepeatMode]:
    """Map SoCo play_mode string to (shuffle, repeat)."""
    mapping: dict[str, tuple[bool, RepeatMode]] = {
        "NORMAL": (False, "OFF"),
        "SHUFFLE_NOREPEAT": (True, "OFF"),
        "SHUFFLE": (True, "ALL"),
        "REPEAT_ALL": (False, "ALL"),
        "SHUFFLE_REPEAT_ONE": (True, "ONE"),
        "REPEAT_ONE": (False, "ONE"),
    }
    return mapping.get((mode or "NORMAL").upper(), (False, "OFF"))


def flags_to_play_mode(shuffle: bool, repeat: RepeatMode) -> str:
    """Map (shuffle, repeat) back to SoCo PLAY_MODES string."""
    if shuffle and repeat == "ALL":
        return "SHUFFLE"
    if shuffle and repeat == "ONE":
        return "SHUFFLE_REPEAT_ONE"
    if shuffle and repeat == "OFF":
        return "SHUFFLE_NOREPEAT"
    if not shuffle and repeat == "ALL":
        return "REPEAT_ALL"
    if not shuffle and repeat == "ONE":
        return "REPEAT_ONE"
    return "NORMAL"


def classify_favorite_uri(uri: str | None) -> tuple[str, bool, str | None]:
    """Return (kind, playable, service) for a Sonos favorite resource URI."""
    if not uri:
        return "other", False, None
    lower = uri.lower()
    service: str | None = None
    match = _SID_RE.search(lower)
    if match:
        sid = match.group(1)
        service = {
            "201": "amazon",
            "303": "tunein",
            "2": "spotify",
            "9": "spotify",
            "12": "spotify",
        }.get(sid)
    if lower.startswith(
        ("x-sonosapi-stream:", "x-rincon-mp3radio:", "x-sonosapi-radio:", "http://", "https://")
    ):
        return "stream", True, service
    if lower.startswith(("x-rincon-cpcontainer:", "x-rincon-playlist:")):
        return "container", True, service
    return "other", True, service


def _extract_attr(obj: Any, attr: str, default: Any = None) -> Any:
    try:
        val = getattr(obj, attr)
        return default if val is None else val
    except Exception:
        return default


def _extract_didl_art(item: Any) -> str | None:
    return _extract_attr(item, "album_art_uri", None)


class SonosManager:
    """Thread- and async-safe manager for Sonos speakers via SoCo."""

    def __init__(
        self,
        settings: Settings,
        db: Database,
        *,
        speaker_factory: Callable[[str], Any] = SoCo,
        discover_fn: Callable[..., Any] | None = None,
    ) -> None:
        self.settings = settings
        self.db = db
        self._speaker_factory = speaker_factory
        self._discover_fn = discover_fn or soco.discover
        self._cache_lock = threading.RLock()
        self._device_locks: dict[str, asyncio.Lock] = {}
        self._speakers_by_ip: dict[str, Any] = {}
        self._ip_by_uid: dict[str, str] = {}
        self._last_devices: dict[str, DeviceInfo] = {}
        self._last_groups: list[SpeakerGroup] = []
        self._status_callback: Callable[[DeviceStatus], None] | None = None

    def set_status_callback(self, callback: Callable[[DeviceStatus], None]) -> None:
        self._status_callback = callback

    def _get_device_lock(self, key: str) -> asyncio.Lock:
        with self._cache_lock:
            lock = self._device_locks.get(key)
            if lock is None:
                lock = asyncio.Lock()
                self._device_locks[key] = lock
            return lock

    async def _run_blocking(self, fn: Callable[..., Any], *args: Any, **kwargs: Any) -> Any:
        try:
            return await asyncio.wait_for(
                asyncio.to_thread(fn, *args, **kwargs),
                timeout=self.settings.SONOS_CALL_TIMEOUT_SECONDS,
            )
        except TimeoutError as exc:
            raise ApiError(
                503,
                "DEVICE_UNREACHABLE",
                "Zeitüberschreitung bei der Verbindung zum Sonos-Lautsprecher.",
            ) from exc

    def _configured_ips(self) -> list[tuple[str, str | None, str | None]]:
        """Return list of (ip, manual_id, room_name) from SQLite + default IP."""
        entries: list[tuple[str, str | None, str | None]] = []
        seen: set[str] = set()
        for row in self.db.list_manual_devices():
            ip = row["ip_address"]
            if ip not in seen:
                seen.add(ip)
                entries.append((ip, row["id"], row.get("room_name")))
        default_ip = (self.settings.SONOS_DEFAULT_SPEAKER_IP or "").strip()
        if default_ip and default_ip not in seen:
            entries.append((default_ip, None, None))
        return entries

    def get_known_speaker_ips(self) -> set[str]:
        """Return all known Sonos speaker IP addresses for SSRF artwork allowlisting."""
        with self._cache_lock:
            ips = set(self._speakers_by_ip.keys())
            ips.update(info.ip_address for info in self._last_devices.values() if info.ip_address)
        for ip, _, _ in self._configured_ips():
            ips.add(ip)
        return ips

    def get_known_device_count(self) -> int:
        with self._cache_lock:
            if self._last_devices:
                return len(self._last_devices)
        return len(self._configured_ips())

    def get_cached_speaker_sync(self, device_id: str | None = None) -> Any | None:
        with self._cache_lock:
            if device_id:
                ip = self._ip_by_uid.get(device_id)
                if ip and ip in self._speakers_by_ip:
                    return self._speakers_by_ip[ip]
                if device_id in self._speakers_by_ip:
                    return self._speakers_by_ip[device_id]
                return None
            if self._speakers_by_ip:
                return next(iter(self._speakers_by_ip.values()))
        # Fall back to configured default IP
        default_ip = (self.settings.SONOS_DEFAULT_SPEAKER_IP or "").strip()
        if default_ip:
            try:
                sp = self._speaker_factory(default_ip)
                with self._cache_lock:
                    self._speakers_by_ip[default_ip] = sp
                return sp
            except Exception:
                return None
        return None

    def _get_or_create_speaker_by_ip(self, ip: str) -> Any:
        with self._cache_lock:
            existing = self._speakers_by_ip.get(ip)
        if existing is not None:
            return existing
        sp = self._speaker_factory(ip)
        with self._cache_lock:
            self._speakers_by_ip[ip] = sp
        return sp

    def _resolve_speaker_sync(self, device_id: str) -> Any:
        with self._cache_lock:
            ip = self._ip_by_uid.get(device_id)
            if ip and ip in self._speakers_by_ip:
                return self._speakers_by_ip[ip]
            if device_id in self._speakers_by_ip:
                return self._speakers_by_ip[device_id]
        # Check manual devices & default IP
        for entry_ip, manual_id, _ in self._configured_ips():
            if device_id in (entry_ip, manual_id):
                return self._get_or_create_speaker_by_ip(entry_ip)
            try:
                sp = self._get_or_create_speaker_by_ip(entry_ip)
                uid = str(getattr(sp, "uid", "") or "")
                if uid:
                    with self._cache_lock:
                        self._ip_by_uid[uid] = entry_ip
                    if uid == device_id:
                        return sp
            except Exception:
                continue
        raise ApiError(404, "NOT_FOUND", f"Sonos-Gerät nicht gefunden: {device_id}")

    async def get_speaker(self, device_id: str) -> Any:
        return await self._run_blocking(self._resolve_speaker_sync, device_id)

    async def get_default_speaker(self) -> Any:
        def _resolve() -> Any:
            sp = self.get_cached_speaker_sync()
            if sp is None:
                raise ApiError(503, "DEVICE_UNREACHABLE", "Kein Sonos-Lautsprecher verfügbar.")
            return sp

        return await self._run_blocking(_resolve)

    def _probe_speaker_sync(
        self, ip: str, manual_room: str | None = None
    ) -> tuple[DeviceInfo, Any | None]:
        sp = self._get_or_create_speaker_by_ip(ip)
        try:
            uid = str(sp.uid)
            info = sp.get_speaker_info(refresh=True) or {}
            room_name = str(info.get("zone_name") or sp.player_name or manual_room or ip)
            model_name = str(info.get("model_name") or "")
            model_number = str(info.get("model_number") or "")
            firmware = str(info.get("software_version") or "")
            display_ver = str(info.get("display_version") or "")
            volume = int(_extract_attr(sp, "volume", 0) or 0)
            mute = bool(_extract_attr(sp, "mute", False))
            is_coord = bool(_extract_attr(sp, "is_coordinator", True))
            group = _extract_attr(sp, "group", None)
            if group is not None and getattr(group, "coordinator", None) is not None:
                coord_id = str(group.coordinator.uid)
                group_id = str(getattr(group, "uid", coord_id))
                group_members = [str(m.uid) for m in (getattr(group, "members", None) or [sp])]
            else:
                coord_id = uid
                group_id = uid
                group_members = [uid]
            device_info = DeviceInfo(
                id=uid,
                name=room_name,
                ip_address=ip,
                model_name=model_name,
                model_number=model_number,
                firmware_version=firmware,
                display_version=display_ver,
                online=True,
                is_coordinator=is_coord,
                coordinator_id=coord_id,
                volume=volume,
                mute=mute,
                group_id=group_id,
                group_members=group_members,
            )
            with self._cache_lock:
                self._speakers_by_ip[ip] = sp
                self._ip_by_uid[uid] = ip
            return device_info, sp
        except Exception as exc:
            logger.warning("Speaker unreachable at %s: %s", ip, exc)
            fallback_id = f"manual:{ip}"
            for row in self.db.list_manual_devices():
                if row["ip_address"] == ip:
                    fallback_id = row["id"]
                    manual_room = manual_room or row.get("room_name")
                    break
            return (
                DeviceInfo(
                    id=fallback_id,
                    name=manual_room or ip,
                    ip_address=ip,
                    online=False,
                    is_coordinator=True,
                    coordinator_id=fallback_id,
                    group_id=fallback_id,
                    group_members=[fallback_id],
                ),
                None,
            )

    def _build_groups_sync(
        self, devices: list[DeviceInfo], live_speakers: list[Any]
    ) -> list[SpeakerGroup]:
        device_by_id = {d.id: d for d in devices}
        groups: list[SpeakerGroup] = []
        seen_group_ids: set[str] = set()

        for sp in live_speakers:
            try:
                all_groups = list(getattr(sp, "all_groups", None) or [])
            except Exception:
                continue
            for grp in all_groups:
                coord = getattr(grp, "coordinator", None)
                if coord is None:
                    continue
                coord_id = str(coord.uid)
                grp_id = str(getattr(grp, "uid", coord_id))
                if grp_id in seen_group_ids:
                    continue
                seen_group_ids.add(grp_id)
                members = list(getattr(grp, "members", None) or [coord])
                member_ids = [str(m.uid) for m in members]
                member_names = [
                    device_by_id[mid].name
                    if mid in device_by_id
                    else str(getattr(m, "player_name", mid))
                    for mid, m in zip(member_ids, members, strict=False)
                ]
                coord_name = (
                    device_by_id[coord_id].name
                    if coord_id in device_by_id
                    else str(getattr(coord, "player_name", coord_id))
                )
                groups.append(
                    SpeakerGroup(
                        id=grp_id,
                        coordinator_id=coord_id,
                        coordinator_name=coord_name,
                        member_ids=member_ids,
                        member_names=member_names,
                        volume=int(
                            _extract_attr(grp, "volume", _extract_attr(coord, "volume", 0)) or 0
                        ),
                        mute=bool(_extract_attr(grp, "mute", _extract_attr(coord, "mute", False))),
                    )
                )

        if not groups:
            by_coord: dict[str, list[DeviceInfo]] = {}
            for dev in devices:
                cid = dev.coordinator_id or dev.id
                by_coord.setdefault(cid, []).append(dev)
            for cid, members in by_coord.items():
                coord_dev = device_by_id.get(cid, members[0])
                groups.append(
                    SpeakerGroup(
                        id=coord_dev.group_id or cid,
                        coordinator_id=cid,
                        coordinator_name=coord_dev.name,
                        member_ids=[m.id for m in members],
                        member_names=[m.name for m in members],
                        volume=coord_dev.volume,
                        mute=coord_dev.mute,
                    )
                )
        return groups

    def _discover_sync(self, run_ssdp: bool = True) -> DeviceListResponse:
        candidate_ips: dict[str, str | None] = {}
        if run_ssdp:
            try:
                found = (
                    self._discover_fn(timeout=self.settings.SONOS_DISCOVERY_TIMEOUT_SECONDS)
                    or set()
                )
                for sp in found:
                    ip = str(getattr(sp, "ip_address", "") or "")
                    if ip:
                        candidate_ips[ip] = None
                        with self._cache_lock:
                            self._speakers_by_ip[ip] = sp
            except Exception as exc:
                logger.warning("SSDP discovery failed: %s", exc)
        for ip, _manual_id, room_name in self._configured_ips():
            candidate_ips.setdefault(ip, room_name)

        devices: list[DeviceInfo] = []
        live_speakers: list[Any] = []
        for ip, room_name in candidate_ips.items():
            dev, sp = self._probe_speaker_sync(ip, room_name)
            devices.append(dev)
            if sp is not None:
                live_speakers.append(sp)

        devices.sort(key=lambda d: (not d.online, d.name.lower(), d.ip_address))
        groups = self._build_groups_sync(devices, live_speakers)
        with self._cache_lock:
            self._last_devices = {d.id: d for d in devices}
            self._last_groups = groups
        return DeviceListResponse(devices=devices, groups=groups)

    async def list_devices(self) -> DeviceListResponse:
        with self._cache_lock:
            cached = list(self._last_devices.values())
            groups = list(self._last_groups)
        if cached:
            return DeviceListResponse(devices=cached, groups=groups)
        return await self._run_blocking(self._discover_sync, False)

    async def discover_devices(self) -> DeviceListResponse:
        return await self._run_blocking(self._discover_sync, True)

    async def add_manual_device(self, ip_address: str, room_name: str | None = None) -> DeviceInfo:
        valid_ip = validate_ip_address(ip_address)
        dev, _ = await self._run_blocking(self._probe_speaker_sync, valid_ip, room_name)
        stored = self.db.upsert_manual_device(
            valid_ip,
            room_name=room_name or (dev.name if dev.online else None),
            device_id=dev.id if dev.online else None,
        )
        if not dev.online:
            dev = dev.model_copy(update={"id": stored["id"]})
        with self._cache_lock:
            self._last_devices[dev.id] = dev
        return dev

    async def delete_manual_device(self, device_id: str) -> bool:
        removed = self.db.delete_manual_device(device_id)
        if not removed:
            return False
        with self._cache_lock:
            self._last_devices.pop(removed["id"], None)
            ip = removed["ip_address"]
            if ip != self.settings.SONOS_DEFAULT_SPEAKER_IP:
                self._speakers_by_ip.pop(ip, None)
        return True

    def _read_sound_sync(self, sp: Any, device_id: str) -> SoundSettings:
        bass = treble = balance = None
        loudness = None
        sup_bass = sup_treble = sup_loudness = sup_balance = False

        try:
            bass = int(sp.bass)
            sup_bass = True
        except (
            SoCoUPnPException,
            SoCoException,
            AttributeError,
            NotImplementedError,
            ValueError,
            TypeError,
        ):
            pass

        try:
            treble = int(sp.treble)
            sup_treble = True
        except (
            SoCoUPnPException,
            SoCoException,
            AttributeError,
            NotImplementedError,
            ValueError,
            TypeError,
        ):
            pass

        try:
            loudness = bool(sp.loudness)
            sup_loudness = True
        except (
            SoCoUPnPException,
            SoCoException,
            AttributeError,
            NotImplementedError,
            ValueError,
            TypeError,
        ):
            pass

        try:
            raw_bal = sp.balance
            if isinstance(raw_bal, tuple | list) and len(raw_bal) == 2:
                balance = tuple_to_balance(raw_bal)
                sup_balance = True
        except (
            SoCoUPnPException,
            SoCoException,
            AttributeError,
            NotImplementedError,
            ValueError,
            TypeError,
        ):
            pass

        return SoundSettings(
            device_id=device_id,
            bass=bass,
            treble=treble,
            loudness=loudness,
            balance=balance,
            supports_bass=sup_bass,
            supports_treble=sup_treble,
            supports_loudness=sup_loudness,
            supports_balance=sup_balance,
        )

    def _read_status_sync(self, sp: Any, device_id: str) -> DeviceStatus:
        try:
            tinfo = sp.get_current_transport_info() or {}
            track_raw = sp.get_current_track_info() or {}
            transport_state = str(tinfo.get("current_transport_state") or "STOPPED")
            volume = int(_extract_attr(sp, "volume", 0) or 0)
            mute = bool(_extract_attr(sp, "mute", False))
            shuffle, repeat = play_mode_to_flags(_extract_attr(sp, "play_mode", "NORMAL"))
            crossfade = bool(_extract_attr(sp, "cross_fade", False))
            sleep_raw = None
            try:
                sleep_raw = sp.get_sleep_timer()
            except Exception:
                sleep_raw = None
            sleep_sec = int(sleep_raw) if sleep_raw is not None else None

            duration = parse_time_to_seconds(track_raw.get("duration"))
            position = parse_time_to_seconds(track_raw.get("position"))
            remaining = max(0, duration - position) if duration > 0 else 0
            q_pos_raw = track_raw.get("playlist_position")
            q_pos: int | None = None
            try:
                if q_pos_raw is not None and int(q_pos_raw) > 0:
                    q_pos = int(q_pos_raw) - 1
            except (TypeError, ValueError):
                q_pos = None

            uri = str(track_raw.get("uri") or "") or None
            source = detect_source(uri)
            raw_art = track_raw.get("album_art")
            abs_art = make_speaker_artwork_url(str(sp.ip_address), raw_art)
            proxied_art = wrap_artwork_url(abs_art)
            can_seek = duration > 0 and source not in {"TUNEIN", "RADIO"}

            current_track: TrackInfo | None = None
            if any(track_raw.get(k) for k in ("title", "artist", "album", "uri")):
                current_track = TrackInfo(
                    title=str(track_raw.get("title") or ""),
                    artist=str(track_raw.get("artist") or ""),
                    album=str(track_raw.get("album") or ""),
                    album_art_url=proxied_art,
                    duration_seconds=duration,
                    position_seconds=position,
                    remaining_seconds=remaining,
                    queue_position=q_pos,
                    source=source,
                    uri=uri,
                    can_seek=can_seek,
                )

            sound = self._read_sound_sync(sp, str(getattr(sp, "uid", device_id)))
            room_name = str(_extract_attr(sp, "player_name", device_id))
            uid = str(_extract_attr(sp, "uid", device_id))
            return DeviceStatus(
                device_id=uid,
                room_name=room_name,
                online=True,
                transport_state=transport_state,
                volume=volume,
                mute=mute,
                shuffle=shuffle,
                repeat=repeat,
                crossfade=crossfade,
                sleep_timer_seconds=sleep_sec,
                current_track=current_track,
                sound=sound,
                updated_at=_utc_now_iso(),
            )
        except Exception as exc:
            logger.warning("Failed reading status for %s: %s", device_id, exc)
            raise ApiError(
                503,
                "DEVICE_UNREACHABLE",
                f"Sonos-Lautsprecher nicht erreichbar: {device_id}",
            ) from exc

    def read_status_sync_safe(self, sp: Any, device_id: str) -> DeviceStatus:
        """Public sync helper for background event/polling threads."""
        return self._read_status_sync(sp, device_id)

    async def get_status(self, device_id: str) -> DeviceStatus:
        sp = await self.get_speaker(device_id)
        return await self._run_blocking(self._read_status_sync, sp, device_id)

    def _emit_status(self, status: DeviceStatus) -> None:
        if self._status_callback is not None:
            try:
                self._status_callback(status)
            except Exception:
                pass

    async def get_sound(self, device_id: str) -> SoundSettings:
        sp = await self.get_speaker(device_id)
        return await self._run_blocking(self._read_sound_sync, sp, device_id)

    async def update_sound(
        self,
        device_id: str,
        *,
        bass: int | None = None,
        treble: int | None = None,
        loudness: bool | None = None,
        balance: int | None = None,
    ) -> SoundSettings:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _apply() -> SoundSettings:
                if bass is not None:
                    sp.bass = max(-10, min(10, int(bass)))
                if treble is not None:
                    sp.treble = max(-10, min(10, int(treble)))
                if loudness is not None:
                    sp.loudness = bool(loudness)
                if balance is not None:
                    sp.balance = balance_to_tuple(balance)
                return self._read_sound_sync(sp, str(getattr(sp, "uid", device_id)))

            return await self._run_blocking(_apply)

    async def create_group(self, coordinator_id: str, member_ids: list[str]) -> SpeakerGroup:
        coord = await self.get_speaker(coordinator_id)

        def _join() -> SpeakerGroup:
            for mid in member_ids:
                if mid == coordinator_id:
                    continue
                member = self._resolve_speaker_sync(mid)
                member.join(coord)
            refreshed = self._discover_sync(run_ssdp=False)
            for grp in refreshed.groups:
                if grp.coordinator_id == str(getattr(coord, "uid", coordinator_id)):
                    return grp
            return SpeakerGroup(
                id=str(getattr(coord, "uid", coordinator_id)),
                coordinator_id=str(getattr(coord, "uid", coordinator_id)),
                coordinator_name=str(getattr(coord, "player_name", coordinator_id)),
                member_ids=list({coordinator_id, *member_ids}),
                member_names=[],
                volume=int(_extract_attr(coord, "volume", 0) or 0),
                mute=bool(_extract_attr(coord, "mute", False)),
            )

        return await self._run_blocking(_join)

    async def remove_group_member(self, coordinator_id: str, device_id: str) -> None:
        _ = await self.get_speaker(coordinator_id)
        member = await self.get_speaker(device_id)
        await self._run_blocking(member.unjoin)

    async def set_group_volume(self, coordinator_id: str, volume: int) -> None:
        coord = await self.get_speaker(coordinator_id)

        def _set() -> None:
            grp = getattr(coord, "group", None)
            if grp is not None:
                grp.volume = max(0, min(100, int(volume)))
            else:
                coord.volume = max(0, min(100, int(volume)))

        await self._run_blocking(_set)

    async def set_group_mute(self, coordinator_id: str, mute: bool) -> None:
        coord = await self.get_speaker(coordinator_id)

        def _set() -> None:
            grp = getattr(coord, "group", None)
            if grp is not None:
                grp.mute = bool(mute)
            else:
                coord.mute = bool(mute)

        await self._run_blocking(_set)

    async def _run_playback_action(
        self, device_id: str, action: Callable[[Any], None]
    ) -> DeviceStatus:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _exec() -> DeviceStatus:
                action(sp)
                return self._read_status_sync(sp, device_id)

            status = await self._run_blocking(_exec)
            self._emit_status(status)
            return status

    async def play(self, device_id: str) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.play())

    async def pause(self, device_id: str) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.pause())

    async def stop(self, device_id: str) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.stop())

    async def next_track(self, device_id: str) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.next())

    async def previous_track(self, device_id: str) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.previous())

    async def seek(self, device_id: str, position_seconds: int) -> DeviceStatus:
        pos_str = format_seconds_to_time(position_seconds)
        return await self._run_playback_action(device_id, lambda sp: sp.seek(pos_str))

    async def set_volume(
        self, device_id: str, *, volume: int | None = None, delta: int | None = None
    ) -> DeviceStatus:
        if volume is None and delta is None:
            raise ApiError(422, "VALIDATION_ERROR", "Entweder volume oder delta angeben.")

        def _apply(sp: Any) -> None:
            if volume is not None:
                sp.volume = max(0, min(100, int(volume)))
            elif delta is not None:
                current = int(_extract_attr(sp, "volume", 0) or 0)
                sp.volume = max(0, min(100, current + int(delta)))

        return await self._run_playback_action(device_id, _apply)

    async def set_mute(self, device_id: str, mute: bool) -> DeviceStatus:
        return await self._run_playback_action(
            device_id, lambda sp: setattr(sp, "mute", bool(mute))
        )

    async def set_mode(
        self,
        device_id: str,
        *,
        shuffle: bool | None = None,
        repeat: RepeatMode | None = None,
        crossfade: bool | None = None,
    ) -> DeviceStatus:
        def _apply(sp: Any) -> None:
            if shuffle is not None or repeat is not None:
                cur_shuffle, cur_repeat = play_mode_to_flags(
                    _extract_attr(sp, "play_mode", "NORMAL")
                )
                new_shuffle = cur_shuffle if shuffle is None else bool(shuffle)
                new_repeat = cur_repeat if repeat is None else repeat
                sp.play_mode = flags_to_play_mode(new_shuffle, new_repeat)
            if crossfade is not None:
                sp.cross_fade = bool(crossfade)

        return await self._run_playback_action(device_id, _apply)

    async def set_sleep_timer(self, device_id: str, seconds: int | None) -> DeviceStatus:
        target = None if seconds is None or seconds == 0 else int(seconds)
        return await self._run_playback_action(device_id, lambda sp: sp.set_sleep_timer(target))

    def _read_queue_sync(
        self, sp: Any, device_id: str, start: int = 0, count: int = 100
    ) -> QueueResponse:
        q = sp.get_queue(start=start, max_items=count, full_album_art_uri=True)
        total = int(getattr(q, "total_matches", len(q)) or len(q))
        cur_pos: int | None = None
        try:
            track_info = sp.get_current_track_info() or {}
            raw_pos = track_info.get("playlist_position")
            if raw_pos is not None and int(raw_pos) > 0:
                cur_pos = int(raw_pos) - 1
        except Exception:
            cur_pos = None

        items: list[QueueItem] = []
        for offset, item in enumerate(q):
            idx = start + offset
            resources = getattr(item, "resources", None) or []
            uri = (
                str(resources[0].uri) if resources and getattr(resources[0], "uri", None) else None
            )
            raw_art = _extract_didl_art(item)
            abs_art = make_speaker_artwork_url(str(sp.ip_address), raw_art)
            duration_raw = None
            if resources:
                duration_raw = getattr(resources[0], "duration", None)
            items.append(
                QueueItem(
                    index=idx,
                    title=str(_extract_attr(item, "title", "")),
                    artist=str(_extract_attr(item, "creator", "")),
                    album=str(_extract_attr(item, "album", "")),
                    album_art_url=wrap_artwork_url(abs_art),
                    duration_seconds=parse_time_to_seconds(duration_raw),
                    uri=uri,
                    is_current=(cur_pos == idx),
                )
            )
        return QueueResponse(device_id=str(getattr(sp, "uid", device_id)), total=total, items=items)

    async def get_queue(self, device_id: str, start: int = 0, count: int = 100) -> QueueResponse:
        sp = await self.get_speaker(device_id)
        return await self._run_blocking(self._read_queue_sync, sp, device_id, start, count)

    async def add_uri_to_queue(
        self,
        device_id: str,
        *,
        uri: str,
        title: str,
        artist: str | None = None,
        album: str | None = None,
        album_art_url: str | None = None,
        meta: str | None = None,
        play_next: bool = False,
        position: int | None = None,
    ) -> QueueMutationResponse:
        parsed = urlsplit((uri or "").strip())
        if not parsed.scheme:
            raise ApiError(422, "VALIDATION_ERROR", "Ungültige Queue-URI.")

        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _add() -> QueueMutationResponse:
                didl_meta = meta or to_didl_string(
                    DidlMusicTrack(
                        title=title,
                        parent_id="0",
                        item_id=f"custom:{abs(hash(uri))}",
                        creator=artist or "",
                        album=album or "",
                        album_art_uri=album_art_url,
                        resources=[DidlResource(uri=uri, protocol_info="http-get:*:audio/mpeg:*")],
                    )
                )
                desired = 0 if position is None else int(position) + 1
                resp = sp.avTransport.AddURIToQueue(
                    [
                        ("InstanceID", 0),
                        ("EnqueuedURI", uri),
                        ("EnqueuedURIMetaData", didl_meta),
                        ("DesiredFirstTrackNumberEnqueued", desired),
                        ("EnqueueAsNext", 1 if play_next else 0),
                    ]
                )
                pos_1based = int(resp.get("FirstTrackNumberEnqueued", 1))
                total = int(resp.get("NewQueueLength", pos_1based))
                return QueueMutationResponse(
                    ok=True,
                    device_id=str(getattr(sp, "uid", device_id)),
                    position=max(0, pos_1based - 1),
                    total=total,
                    message="Zur Warteschlange hinzugefügt.",
                )

            return await self._run_blocking(_add)

    async def play_from_queue(self, device_id: str, index: int) -> DeviceStatus:
        return await self._run_playback_action(device_id, lambda sp: sp.play_from_queue(int(index)))

    async def reorder_queue(self, device_id: str, from_index: int, to_index: int) -> QueueResponse:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _reorder() -> QueueResponse:
                if from_index != to_index:
                    # UPnP ReorderTracksInQueue uses 1-based indices evaluated before removal.
                    insert_before = to_index + 2 if to_index > from_index else to_index + 1
                    sp.avTransport.ReorderTracksInQueue(
                        [
                            ("InstanceID", 0),
                            ("StartingIndex", from_index + 1),
                            ("NumberOfTracks", 1),
                            ("InsertBefore", insert_before),
                            ("UpdateID", 0),
                        ]
                    )
                return self._read_queue_sync(sp, device_id, 0, 100)

            return await self._run_blocking(_reorder)

    async def remove_from_queue(self, device_id: str, index: int) -> QueueResponse:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _remove() -> QueueResponse:
                sp.remove_from_queue(int(index))
                return self._read_queue_sync(sp, device_id, 0, 100)

            return await self._run_blocking(_remove)

    async def clear_queue(self, device_id: str) -> None:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)
            await self._run_blocking(sp.clear_queue)

    async def save_queue(self, device_id: str, title: str) -> QueueSaveResponse:
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _save() -> QueueSaveResponse:
                try:
                    pl = sp.create_sonos_playlist_from_queue(title)
                    pl_id = str(getattr(pl, "item_id", title))
                    return QueueSaveResponse(
                        ok=True, saved_as="sonos_playlist", title=title, id=pl_id
                    )
                except (SoCoUPnPException, SoCoException) as exc:
                    logger.warning("Sonos playlist save failed, falling back to SQLite: %s", exc)
                    q = self._read_queue_sync(sp, device_id, 0, 500)
                    saved = self.db.save_local_playlist(
                        title, [item.model_dump() for item in q.items]
                    )
                    return QueueSaveResponse(
                        ok=True, saved_as="local_playlist", title=title, id=saved["id"]
                    )

            return await self._run_blocking(_save)

    def _list_sonos_favorites_sync(self, sp: Any) -> list[FavoriteItem]:
        favs = sp.music_library.get_sonos_favorites() or []
        results: list[FavoriteItem] = []
        for fav in favs:
            resources = getattr(fav, "resources", None) or []
            uri = (
                str(resources[0].uri) if resources and getattr(resources[0], "uri", None) else None
            )
            meta = str(getattr(fav, "resource_meta_data", "") or "") or None
            kind, playable, service = classify_favorite_uri(uri)
            raw_art = _extract_didl_art(fav)
            abs_art = make_speaker_artwork_url(str(sp.ip_address), raw_art)
            desc = getattr(fav, "description", None)
            results.append(
                FavoriteItem(
                    id=str(getattr(fav, "item_id", getattr(fav, "title", ""))),
                    source="sonos",
                    title=str(getattr(fav, "title", "")),
                    subtitle=str(desc) if desc else (service.title() if service else None),
                    kind=kind,
                    uri=uri,
                    album_art_url=wrap_artwork_url(abs_art),
                    playable=playable,
                    is_quick_tile=False,
                    item_id=str(getattr(fav, "item_id", "")),
                    item_type=kind,
                    service=service,
                    meta=meta,
                )
            )
        return results

    async def list_sonos_favorites(self) -> list[FavoriteItem]:
        sp = await self.get_default_speaker()
        return await self._run_blocking(self._list_sonos_favorites_sync, sp)

    async def play_uri_or_container(
        self,
        device_id: str,
        *,
        uri: str,
        title: str,
        meta: str | None = None,
        kind: str = "stream",
        replace_queue: bool = False,
    ) -> PlayResult:
        if not uri:
            raise ApiError(400, "NOT_SUPPORTED", "Dieser Eintrag besitzt keine abspielbare URI.")

        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _play() -> PlayResult:
                if kind == "container" or uri.lower().startswith(
                    ("x-rincon-cpcontainer:", "x-rincon-playlist:")
                ):
                    if not meta:
                        container = DidlPlaylistContainer(
                            title=title,
                            parent_id="0",
                            item_id=uri,
                            resources=[
                                DidlResource(uri=uri, protocol_info="x-rincon-cpcontainer:*:*:*")
                            ],
                        )
                        didl_meta = to_didl_string(container)
                    else:
                        didl_meta = meta
                    # Validate non-empty URI & metadata before clearing queue!
                    if not uri.strip() or not didl_meta.strip():
                        raise ApiError(
                            400, "NOT_SUPPORTED", "Container kann nicht abgespielt werden."
                        )
                    if replace_queue:
                        sp.clear_queue()
                    resp = sp.avTransport.AddURIToQueue(
                        [
                            ("InstanceID", 0),
                            ("EnqueuedURI", uri),
                            ("EnqueuedURIMetaData", didl_meta),
                            ("DesiredFirstTrackNumberEnqueued", 0),
                            ("EnqueueAsNext", 0),
                        ]
                    )
                    pos_1based = int(resp.get("FirstTrackNumberEnqueued", 1))
                    sp.play_from_queue(max(0, pos_1based - 1))
                else:
                    sp.play_uri(uri, meta=meta or "", title=title)
                status = self._read_status_sync(sp, device_id)
                return PlayResult(
                    ok=True,
                    device_id=status.device_id,
                    message=f"Wiedergabe gestartet: {title}",
                    status=status,
                )

            result = await self._run_blocking(_play)
            if result.status:
                self._emit_status(result.status)
            return result

    async def play_soco_item(
        self,
        device_id: str,
        item: Any,
        *,
        action: str = "play_now",
        shuffle: bool = False,
        title: str = "",
        validate_fn: Callable[[], None] | None = None,
    ) -> PlayResult:
        """Play or enqueue a SoCo MusicService item with validation BEFORE queue clear."""
        async with self._get_device_lock(device_id):
            sp = await self.get_speaker(device_id)

            def _exec() -> PlayResult:
                if validate_fn is not None:
                    validate_fn()
                if action == "play_now":
                    sp.clear_queue()
                    pos = int(sp.add_to_queue(item))
                    if shuffle:
                        sp.play_mode = "SHUFFLE_NOREPEAT"
                    sp.play_from_queue(max(0, pos - 1))
                    msg = f"Wiedergabe gestartet: {title}"
                elif action == "play_next":
                    sp.add_to_queue(item, as_next=True)
                    msg = f"Als Nächstes eingereiht: {title}"
                else:
                    sp.add_to_queue(item)
                    msg = f"Zur Warteschlange hinzugefügt: {title}"
                status = self._read_status_sync(sp, device_id)
                return PlayResult(ok=True, device_id=status.device_id, message=msg, status=status)

            result = await self._run_blocking(_exec)
            if result.status:
                self._emit_status(result.status)
            return result
