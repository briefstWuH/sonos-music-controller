"""Local audio library scanner, embedded cover extraction, and Range-aware streaming."""

from __future__ import annotations

import asyncio
import base64
import hashlib
import logging
import mimetypes
import threading
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from mutagen import File as MutagenFile
from mutagen.flac import FLAC, Picture
from mutagen.id3 import ID3
from mutagen.mp4 import MP4

from app.config import Settings
from app.db import Database
from app.errors import ApiError
from app.models import (
    LocalMediaListResponse,
    LocalMediaScanResponse,
    LocalTrack,
    PlayResult,
)
from app.security import build_signed_stream_url
from app.services.sonos_manager import SonosManager

logger = logging.getLogger(__name__)

SUPPORTED_EXTENSIONS = {".mp3", ".flac", ".m4a", ".ogg", ".wav"}
_MIME_BY_EXT = {
    ".mp3": "audio/mpeg",
    ".flac": "audio/flac",
    ".m4a": "audio/mp4",
    ".ogg": "audio/ogg",
    ".wav": "audio/wav",
}


@dataclass(frozen=True)
class IndexedTrack:
    id: str
    path: Path
    title: str
    artist: str
    album: str
    duration_seconds: int
    fmt: str
    size_bytes: int
    has_cover: bool
    media_type: str


def _first_tag(tags: Any, *keys: str) -> str:
    if not tags:
        return ""
    for key in keys:
        val = tags.get(key)
        if val is None:
            continue
        if isinstance(val, list | tuple):
            if val:
                return str(val[0]).strip()
            continue
        if hasattr(val, "text") and val.text:
            return str(val.text[0]).strip()
        text = str(val).strip()
        if text:
            return text
    return ""


def _extract_cover_bytes(path: Path) -> tuple[bytes, str] | None:
    try:
        ext = path.suffix.lower()
        if ext == ".mp3":
            id3 = ID3(path)
            for tag in id3.values():
                if tag.FrameID == "APIC":
                    mime = getattr(tag, "mime", None) or "image/jpeg"
                    return bytes(tag.data), mime
            return None
        if ext == ".flac":
            audio = FLAC(path)
            if audio.pictures:
                pic = audio.pictures[0]
                return bytes(pic.data), pic.mime or "image/jpeg"
            return None
        if ext == ".m4a":
            audio = MP4(path)
            covers = audio.tags.get("covr") if audio.tags else None
            if covers:
                raw = bytes(covers[0])
                mime = (
                    "image/png" if getattr(covers[0], "imageformat", None) == 14 else "image/jpeg"
                )
                return raw, mime
            return None
        if ext == ".ogg":
            audio = MutagenFile(path)
            if audio and audio.tags:
                b64_pics = audio.tags.get("metadata_block_picture")
                if b64_pics:
                    pic = Picture(base64.b64decode(b64_pics[0]))
                    return bytes(pic.data), pic.mime or "image/jpeg"
            return None
    except Exception:
        return None
    return None


def _has_embedded_cover(path: Path) -> bool:
    return _extract_cover_bytes(path) is not None


class LocalMediaService:
    """Indexes local audio files and serves covers & HMAC-signed Range streams."""

    def __init__(self, settings: Settings, db: Database, sonos: SonosManager) -> None:
        self.settings = settings
        self.db = db
        self.sonos = sonos
        self._lock = threading.RLock()
        self._tracks: dict[str, IndexedTrack] = {}
        self._scanned = False

    @property
    def media_dir(self) -> Path:
        return self.settings.SONOS_LOCAL_MEDIA_DIR.expanduser()

    def _scan_sync(self) -> LocalMediaScanResponse:
        root = self.media_dir
        if not root.exists() or not root.is_dir():
            with self._lock:
                self._tracks = {}
                self._scanned = True
            return LocalMediaScanResponse(scanned=0, tracks=0)

        root_resolved = root.resolve()
        found: dict[str, IndexedTrack] = {}
        scanned = 0
        for file_path in sorted(root_resolved.rglob("*")):
            if not file_path.is_file():
                continue
            ext = file_path.suffix.lower()
            if ext not in SUPPORTED_EXTENSIONS:
                continue
            # Ensure symlink/path stays within media_dir
            try:
                resolved = file_path.resolve()
                rel = resolved.relative_to(root_resolved)
            except ValueError:
                continue
            scanned += 1
            track_id = hashlib.sha256(str(rel).encode("utf-8")).hexdigest()[:16]
            title = file_path.stem
            artist = ""
            album = ""
            duration = 0
            try:
                audio = MutagenFile(resolved)
                if audio is not None:
                    duration = int(round(getattr(getattr(audio, "info", None), "length", 0) or 0))
                    tags = getattr(audio, "tags", None)
                    title = _first_tag(tags, "TIT2", "title", "\xa9nam") or title
                    artist = _first_tag(tags, "TPE1", "artist", "\xa9ART")
                    album = _first_tag(tags, "TALB", "album", "\xa9alb")
            except Exception as exc:
                logger.debug("Mutagen failed for %s: %s", file_path.name, exc)

            size_bytes = resolved.stat().st_size
            has_cover = _has_embedded_cover(resolved)
            mime = _MIME_BY_EXT.get(ext) or mimetypes.guess_type(str(resolved))[0] or "audio/mpeg"
            found[track_id] = IndexedTrack(
                id=track_id,
                path=resolved,
                title=title,
                artist=artist,
                album=album,
                duration_seconds=max(0, duration),
                fmt=ext.lstrip("."),
                size_bytes=size_bytes,
                has_cover=has_cover,
                media_type=mime,
            )

        with self._lock:
            self._tracks = found
            self._scanned = True
        return LocalMediaScanResponse(scanned=scanned, tracks=len(found))

    async def scan(self) -> LocalMediaScanResponse:
        return await asyncio.to_thread(self._scan_sync)

    async def list_tracks(
        self, *, query: str = "", index: int = 0, count: int = 100
    ) -> LocalMediaListResponse:
        with self._lock:
            scanned = self._scanned
        if not scanned:
            await self.scan()

        with self._lock:
            all_tracks = list(self._tracks.values())

        q = (query or "").strip().lower()
        if q:
            filtered = [
                t
                for t in all_tracks
                if q in t.title.lower() or q in t.artist.lower() or q in t.album.lower()
            ]
        else:
            filtered = all_tracks

        page = filtered[index : index + count]
        items = [
            LocalTrack(
                id=t.id,
                title=t.title,
                artist=t.artist,
                album=t.album,
                duration_seconds=t.duration_seconds,
                format=t.fmt,
                size_bytes=t.size_bytes,
                has_cover=t.has_cover,
                cover_url=f"/api/v1/local-media/cover/{t.id}" if t.has_cover else None,
            )
            for t in page
        ]
        root = self.media_dir
        return LocalMediaListResponse(
            enabled=root.exists() and root.is_dir(),
            media_dir=str(root),
            total=len(filtered),
            tracks=items,
        )

    def get_track(self, track_id: str) -> IndexedTrack:
        with self._lock:
            track = self._tracks.get(track_id)
        if track is None:
            raise ApiError(404, "NOT_FOUND", f"Lokaler Titel nicht gefunden: {track_id}")
        # Re-verify path containment before reading bytes
        root_resolved = self.media_dir.resolve()
        if not track.path.exists() or not track.path.resolve().is_relative_to(root_resolved):
            raise ApiError(404, "NOT_FOUND", f"Lokale Datei nicht verfügbar: {track_id}")
        return track

    async def get_cover(self, track_id: str) -> tuple[bytes, str]:
        track = self.get_track(track_id)
        cover = await asyncio.to_thread(_extract_cover_bytes, track.path)
        if cover is None:
            raise ApiError(404, "NOT_FOUND", "Kein eingebettetes Cover vorhanden.")
        return cover

    async def play_track(
        self, *, device_id: str, track_id: str, action: str = "play_now"
    ) -> PlayResult:
        track = self.get_track(track_id)
        signed_url = build_signed_stream_url(track_id, self.settings)
        if action == "play_now":
            result = await self.sonos.play_uri_or_container(
                device_id, uri=signed_url, title=track.title, kind="stream"
            )
        else:
            q_res = await self.sonos.add_uri_to_queue(
                device_id,
                uri=signed_url,
                title=track.title,
                artist=track.artist or None,
                album=track.album or None,
                play_next=(action == "play_next"),
            )
            status = await self.sonos.get_status(device_id)
            result = PlayResult(
                ok=True,
                device_id=q_res.device_id,
                message=(
                    f"Als Nächstes eingereiht: {track.title}"
                    if action == "play_next"
                    else f"Zur Warteschlange hinzugefügt: {track.title}"
                ),
                status=status,
            )

        self.db.add_recent_play(
            title=track.title,
            subtitle=track.artist or track.album or "Lokal",
            kind="local",
            service="local",
            item_id=track.id,
            item_type="track",
            album_art_url=f"/api/v1/local-media/cover/{track.id}" if track.has_cover else None,
        )
        return result


def parse_byte_range(range_header: str | None, file_size: int) -> tuple[int, int] | None:
    """Parse HTTP Range header ('bytes=start-end'); return None if absent."""
    if not range_header:
        return None
    header = range_header.strip()
    if not header.lower().startswith("bytes="):
        raise ApiError(416, "VALIDATION_ERROR", "Ungültiger Range-Header.")
    spec = header[6:].split(",", 1)[0].strip()
    if "-" not in spec:
        raise ApiError(416, "VALIDATION_ERROR", "Ungültiger Range-Header.")
    start_str, end_str = spec.split("-", 1)
    if file_size <= 0:
        raise ApiError(416, "VALIDATION_ERROR", "Datei ist leer.")
    try:
        if start_str == "" and end_str != "":
            suffix = int(end_str)
            if suffix <= 0:
                raise ValueError("empty suffix")
            start = max(0, file_size - suffix)
            end = file_size - 1
        else:
            start = int(start_str)
            end = int(end_str) if end_str else file_size - 1
    except ValueError as exc:
        raise ApiError(416, "VALIDATION_ERROR", "Ungültiger Range-Header.") from exc
    if start < 0 or start >= file_size or end < start:
        raise ApiError(416, "VALIDATION_ERROR", "Range außerhalb der Dateigröße.")
    end = min(end, file_size - 1)
    return start, end
