"""Amazon Music SMAPI service using SoCo MusicService + EncryptedFileTokenStore."""

from __future__ import annotations

import asyncio
import logging
import threading
from collections.abc import Callable
from datetime import UTC, datetime
from typing import Any

import requests
from soco.exceptions import MusicServiceAuthException
from soco.music_services import MusicService
from soco.music_services import data_structures as ms_ds

from app.config import Settings
from app.db import Database
from app.errors import ApiError
from app.models import (
    AmazonAuthBeginResponse,
    AmazonAuthStatus,
    MusicItem,
    MusicListResponse,
    MusicPlayRequest,
    MusicServiceInfo,
    PlayResult,
)
from app.security import normalize_artwork_value, wrap_artwork_url
from app.services.sonos_manager import SonosManager, parse_time_to_seconds
from app.services.token_store import (
    EncryptedFileTokenStore,
    clear_pending_auth,
    load_pending_auth,
    save_pending_auth,
)

logger = logging.getLogger(__name__)

AMAZON_SERVICE_NAME = "Amazon Music"
AMAZON_SERVICE_ID = "201"

_ITEM_TYPE_TO_CLASS_KEY: dict[str, str] = {
    "track": "MediaMetadataTrack",
    "episode": "MediaMetadataTrack",
    "stream": "MediaMetadataTrack",
    "album": "MediaCollectionAlbum",
    "playlist": "MediaCollectionPlaylist",
    "artist": "MediaCollectionArtist",
    "podcast": "MediaCollectionContainer",
    "container": "MediaCollectionContainer",
}


def _utc_now_iso() -> str:
    return datetime.now(UTC).isoformat()


def _is_auth_http_error(exc: BaseException) -> bool:
    if isinstance(exc, MusicServiceAuthException):
        return True
    if isinstance(exc, requests.HTTPError):
        resp = getattr(exc, "response", None)
        if resp is not None and getattr(resp, "status_code", None) == 401:
            return True
    return False


def _infer_item_type(item: Any) -> str:
    raw = str(getattr(item, "item_type", "") or "").lower()
    if raw in {"track", "album", "playlist", "artist", "podcast", "episode", "stream", "container"}:
        return raw
    cls_name = item.__class__.__name__.lower()
    for token in ("playlist", "album", "artist", "podcast", "episode", "track", "stream"):
        if token in cls_name:
            return token
    return "container" if bool(getattr(item, "can_enumerate", False)) else "track"


def convert_music_item(item: Any, service: str = "amazon") -> MusicItem:
    """Convert a SoCo MusicServiceItem to our MusicItem schema."""
    tm = getattr(item, "track_metadata", None)
    raw_art = getattr(item, "album_art_uri", None)
    if not raw_art and tm is not None:
        raw_art = getattr(tm, "album_art_uri", None)
    art_str = normalize_artwork_value(raw_art)
    proxied_art = wrap_artwork_url(art_str)

    artist = getattr(item, "artist", None) or (getattr(tm, "artist", None) if tm else None)
    album = getattr(item, "album", None) or (getattr(tm, "album", None) if tm else None)
    duration_raw = (
        getattr(tm, "duration", None) if tm is not None else getattr(item, "duration", None)
    )
    duration_sec = parse_time_to_seconds(str(duration_raw)) if duration_raw else None
    item_type = _infer_item_type(item)

    item_id = str(getattr(item, "id", "") or getattr(item, "item_id", ""))
    title = str(getattr(item, "title", "") or item_id)
    subtitle = str(artist) if artist else (str(album) if album else None)
    can_play = bool(
        getattr(item, "can_play", item_type in {"track", "album", "playlist", "episode", "stream"})
    )
    can_enum = bool(
        getattr(
            item,
            "can_enumerate",
            item_type in {"album", "playlist", "artist", "podcast", "container"},
        )
    )
    return MusicItem(
        id=item_id,
        item_type=item_type,
        title=title,
        subtitle=subtitle,
        artist=str(artist) if artist else None,
        album=str(album) if album else None,
        album_art_url=proxied_art,
        duration_seconds=duration_sec if duration_sec else None,
        can_play=can_play,
        can_enumerate=can_enum,
        service=service,
    )


def build_music_service_item(
    music_service: Any,
    *,
    item_id: str,
    item_type: str,
    title: str,
    artist: str | None = None,
    album: str | None = None,
    album_art_url: str | None = None,
) -> Any:
    """Instantiate a playable SoCo MusicServiceItem from a stable SMAPI item ID."""
    class_key = _ITEM_TYPE_TO_CLASS_KEY.get(item_type, "MediaCollectionContainer")
    cls = ms_ds.get_class(class_key)
    content_dict: dict[str, Any] = {
        "id": item_id,
        "itemType": "track" if item_type in {"track", "episode", "stream"} else item_type,
        "title": title,
    }
    if artist:
        content_dict["artist"] = artist
    if album:
        content_dict["album"] = album
    if album_art_url:
        content_dict["albumArtURI"] = album_art_url
    return cls.from_music_service(music_service, content_dict)


class AmazonMusicService:
    """Manages Amazon Music AppLink authentication, SMAPI browse/search, and playback."""

    def __init__(
        self,
        settings: Settings,
        db: Database,
        sonos: SonosManager,
        *,
        token_store: EncryptedFileTokenStore | None = None,
        service_factory: Callable[..., Any] | None = None,
    ) -> None:
        self.settings = settings
        self.db = db
        self.sonos = sonos
        self.token_store = token_store or EncryptedFileTokenStore(
            config_dir=settings.SONOS_CONFIG_DIR
        )
        self._service_factory = service_factory or (
            lambda name, token_store, device: MusicService(
                name, token_store=token_store, device=device
            )
        )
        self._lock = threading.RLock()
        self._service: Any | None = None
        self._last_checked_at: str | None = None

    def _get_service_sync(self, device: Any | None = None) -> Any:
        with self._lock:
            if self._service is not None:
                return self._service
            sp = device or self.sonos.get_cached_speaker_sync()
            svc = self._service_factory(AMAZON_SERVICE_NAME, self.token_store, sp)
            self._service = svc
            return svc

    def _reset_service(self) -> None:
        with self._lock:
            self._service = None

    async def _run_smapi(self, fn: Callable[..., Any], *args: Any, **kwargs: Any) -> Any:
        try:
            return await asyncio.wait_for(
                asyncio.to_thread(fn, *args, **kwargs),
                timeout=self.settings.SONOS_CALL_TIMEOUT_SECONDS,
            )
        except TimeoutError as exc:
            raise ApiError(
                503,
                "DEVICE_UNREACHABLE",
                "Zeitüberschreitung bei Amazon Music SMAPI.",
            ) from exc
        except ApiError:
            raise
        except Exception as exc:
            if _is_auth_http_error(exc):
                raise ApiError(
                    401,
                    "AMAZON_AUTH_REQUIRED",
                    "Bitte melde dich bei Amazon Music an.",
                ) from exc
            raise

    def is_authenticated_quick(self) -> bool:
        try:
            return self.token_store.has_any_token()
        except Exception:
            return False

    async def get_auth_status(self) -> AmazonAuthStatus:
        def _status() -> AmazonAuthStatus:
            pending_data = load_pending_auth(self.settings.SONOS_CONFIG_DIR)
            pending = bool(pending_data.get("link_code") and pending_data.get("link_device_id"))
            service_id = AMAZON_SERVICE_ID
            authenticated = False
            try:
                authenticated = self.token_store.has_any_token()
                if self._service is not None:
                    service_id = str(getattr(self._service, "service_id", AMAZON_SERVICE_ID))
            except Exception as exc:
                logger.warning("Token store check failed: %s", exc)
                authenticated = False
            self._last_checked_at = _utc_now_iso()
            message = (
                "Bei Amazon Music angemeldet."
                if authenticated
                else ("Anmeldung ausstehend." if pending else "Nicht bei Amazon Music angemeldet.")
            )
            return AmazonAuthStatus(
                authenticated=authenticated,
                pending=pending,
                reg_url=pending_data.get("reg_url") if pending else None,
                link_code=pending_data.get("link_code") if pending else None,
                service_id=service_id,
                last_checked_at=self._last_checked_at,
                message=message,
            )

        return await asyncio.to_thread(_status)

    async def begin_auth(self) -> AmazonAuthBeginResponse:
        sp = await self.sonos.get_default_speaker()

        def _begin() -> AmazonAuthBeginResponse:
            svc = self._get_service_sync(sp)
            reg_url = str(svc.begin_authentication())
            link_code = getattr(svc, "link_code", None)
            link_device_id = getattr(svc, "link_device_id", None)
            if not link_code:
                link_code = getattr(svc, "_link_code", None)
            if not link_device_id:
                link_device_id = getattr(svc, "_link_device_id", None)
            save_pending_auth(
                {
                    "reg_url": reg_url,
                    "link_code": str(link_code) if link_code else "",
                    "link_device_id": str(link_device_id) if link_device_id else "",
                    "household_id": str(getattr(sp, "household_id", "")),
                },
                config_dir=self.settings.SONOS_CONFIG_DIR,
            )
            return AmazonAuthBeginResponse(
                reg_url=reg_url,
                link_code=str(link_code) if link_code else None,
                message="Öffne die URL, melde dich bei Amazon an und bestätige anschließend.",
            )

        return await self._run_smapi(_begin)

    async def complete_auth(self) -> AmazonAuthStatus:
        sp = await self.sonos.get_default_speaker()

        def _complete() -> None:
            pending_data = load_pending_auth(self.settings.SONOS_CONFIG_DIR)
            if not pending_data:
                raise ApiError(400, "VALIDATION_ERROR", "Keine ausstehende Amazon-Anmeldung.")
            svc = self._get_service_sync(sp)
            link_code = pending_data.get("link_code") or None
            link_device_id = pending_data.get("link_device_id") or None
            svc.complete_authentication(link_code=link_code, link_device_id=link_device_id)
            clear_pending_auth(self.settings.SONOS_CONFIG_DIR)
            self._last_checked_at = _utc_now_iso()

        await self._run_smapi(_complete)
        return await self.get_auth_status()

    async def logout(self) -> None:
        def _logout() -> None:
            clear_pending_auth(self.settings.SONOS_CONFIG_DIR)
            self.token_store.clear_all()
            self._reset_service()

        await asyncio.to_thread(_logout)

    async def list_services(self) -> list[MusicServiceInfo]:
        def _build() -> list[MusicServiceInfo]:
            connected = self.is_authenticated_quick()
            categories = ["all", "tracks", "albums", "playlists", "podcasts", "episodes", "artists"]
            service_id = AMAZON_SERVICE_ID
            auth_type = "AppLink"
            try:
                sp = self.sonos.get_cached_speaker_sync()
                if sp is not None:
                    svc = self._get_service_sync(sp)
                    service_id = str(getattr(svc, "service_id", AMAZON_SERVICE_ID))
                    auth_type = str(getattr(svc, "auth_type", "AppLink"))
                    avail = getattr(svc, "available_search_categories", None)
                    if avail:
                        categories = [str(c) for c in avail]
            except Exception as exc:
                logger.warning("Could not query Amazon service metadata: %s", exc)
            return [
                MusicServiceInfo(
                    name=AMAZON_SERVICE_NAME,
                    service_id=service_id,
                    auth_type=auth_type,
                    connected=connected,
                    search_categories=categories,
                )
            ]

        return await asyncio.to_thread(_build)

    async def search(
        self,
        *,
        query: str,
        category: str = "all",
        index: int = 0,
        count: int = 30,
        service: str = "amazon",
    ) -> MusicListResponse:
        if service.lower() != "amazon":
            raise ApiError(400, "NOT_SUPPORTED", f"Dienst nicht unterstützt: {service}")
        sp = await self.sonos.get_default_speaker()

        def _search() -> MusicListResponse:
            svc = self._get_service_sync(sp)
            avail = list(getattr(svc, "available_search_categories", None) or [])
            chosen_cat = category
            if avail and category not in avail:
                chosen_cat = "all" if "all" in avail else avail[0]
            raw_items = list(svc.search(chosen_cat, query, index=index, count=count) or [])
            converted = [convert_music_item(it, service="amazon") for it in raw_items]
            return MusicListResponse(
                service="amazon",
                category=chosen_cat,
                query=query,
                index=index,
                total_returned=len(converted),
                has_more=len(converted) >= count,
                items=converted,
            )

        return await self._run_smapi(_search)

    async def browse(
        self,
        *,
        item_id: str = "root",
        index: int = 0,
        count: int = 50,
        service: str = "amazon",
    ) -> MusicListResponse:
        if service.lower() != "amazon":
            raise ApiError(400, "NOT_SUPPORTED", f"Dienst nicht unterstützt: {service}")
        sp = await self.sonos.get_default_speaker()

        def _browse() -> MusicListResponse:
            svc = self._get_service_sync(sp)
            raw_items = list(svc.get_metadata(item_id, index=index, count=count) or [])
            converted = [convert_music_item(it, service="amazon") for it in raw_items]
            return MusicListResponse(
                service="amazon",
                category=None,
                query=None,
                index=index,
                total_returned=len(converted),
                has_more=len(converted) >= count,
                items=converted,
            )

        return await self._run_smapi(_browse)

    def _validate_item_sync(self, svc: Any, item_id: str, item_type: str) -> None:
        """Verify SMAPI item exists and is accessible BEFORE clearing the speaker queue."""
        try:
            if item_type in {"track", "episode", "stream"}:
                meta = svc.get_media_metadata(item_id)
                if not meta:
                    raise ApiError(404, "NOT_FOUND", f"Titel nicht gefunden: {item_id}")
            else:
                children = list(svc.get_metadata(item_id, index=0, count=1) or [])
                if not children:
                    raise ApiError(
                        400, "NOT_SUPPORTED", "Container ist leer oder nicht abspielbar."
                    )
        except ApiError:
            raise
        except Exception as exc:
            if _is_auth_http_error(exc):
                raise ApiError(
                    401,
                    "AMAZON_AUTH_REQUIRED",
                    "Bitte melde dich bei Amazon Music an.",
                ) from exc
            raise ApiError(
                400,
                "NOT_SUPPORTED",
                f"Element konnte nicht verifiziert werden: {item_id}",
            ) from exc

    async def play_item(self, req: MusicPlayRequest) -> PlayResult:
        if req.service.lower() != "amazon":
            raise ApiError(400, "NOT_SUPPORTED", f"Dienst nicht unterstützt: {req.service}")
        sp = await self.sonos.get_speaker(req.device_id)
        svc = await self._run_smapi(self._get_service_sync, sp)

        item = build_music_service_item(
            svc,
            item_id=req.item_id,
            item_type=req.item_type,
            title=req.title,
            artist=req.artist,
            album=req.album,
            album_art_url=req.album_art_url,
        )

        # Wrap SMAPI validation inside play_soco_item so queue is NEVER cleared before validation!
        try:
            result = await self.sonos.play_soco_item(
                req.device_id,
                item,
                action=req.action,
                shuffle=req.shuffle,
                title=req.title,
                validate_fn=(
                    (lambda: self._validate_item_sync(svc, req.item_id, req.item_type))
                    if req.action == "play_now"
                    else None
                ),
            )
        except Exception as exc:
            if _is_auth_http_error(exc):
                raise ApiError(
                    401,
                    "AMAZON_AUTH_REQUIRED",
                    "Bitte melde dich bei Amazon Music an.",
                ) from exc
            raise

        self.db.add_recent_play(
            title=req.title,
            subtitle=req.artist or req.album,
            kind=req.item_type,
            service=req.service,
            item_id=req.item_id,
            item_type=req.item_type,
            album_art_url=wrap_artwork_url(req.album_art_url),
        )
        return result
