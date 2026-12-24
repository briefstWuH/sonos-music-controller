"""Internet radio CRUD, SSRF-safe async stream validation, and Sonos TuneIn import."""

from __future__ import annotations

import logging
from collections.abc import Callable
from typing import Any
from urllib.parse import urljoin

import httpx

from app.db import Database
from app.errors import ApiError
from app.models import (
    CreateRadioRequest,
    PlayResult,
    RadioImportResponse,
    RadioPlayRequest,
    RadioStation,
    RadioValidateResponse,
    UpdateRadioRequest,
)
from app.security import validate_external_stream_url, wrap_artwork_url
from app.services.sonos_manager import SonosManager

logger = logging.getLogger(__name__)

_PROBE_TIMEOUT_SECONDS = 4.0
_MAX_REDIRECTS = 3
_VALID_CT_PREFIXES = ("audio/", "application/ogg", "video/mp2t")
_VALID_CT_EXACT = {
    "application/vnd.apple.mpegurl",
    "application/x-mpegurl",
    "application/octet-stream",
    "audio/mpegurl",
    "audio/x-mpegurl",
    "audio/x-scpls",
    "audio/aacp",
}


def _is_acceptable_content_type(content_type: str | None) -> bool:
    if not content_type:
        return True
    base = content_type.split(";", 1)[0].strip().lower()
    if base.startswith("text/html"):
        return False
    if any(base.startswith(prefix) for prefix in _VALID_CT_PREFIXES):
        return True
    return base in _VALID_CT_EXACT


class RadioService:
    """Manages custom and imported internet radio stations."""

    def __init__(
        self,
        db: Database,
        sonos: SonosManager,
        *,
        http_client_factory: Callable[[], httpx.AsyncClient] | None = None,
        url_resolver: Callable[[str], list[str]] | None = None,
    ) -> None:
        self.db = db
        self.sonos = sonos
        self._http_client_factory = http_client_factory or (
            lambda: httpx.AsyncClient(
                timeout=httpx.Timeout(_PROBE_TIMEOUT_SECONDS),
                follow_redirects=False,
                headers={"User-Agent": "SonosMusicController/1.0"},
            )
        )
        self._url_resolver = url_resolver

    def list_stations(self) -> list[RadioStation]:
        return [RadioStation(**row) for row in self.db.list_radio_stations()]

    async def validate_stream(self, stream_url: str) -> RadioValidateResponse:
        try:
            current_url = validate_external_stream_url(stream_url, resolver=self._url_resolver)
        except ApiError as exc:
            return RadioValidateResponse(valid=False, error=exc.message)

        try:
            async with self._http_client_factory() as client:
                for _ in range(_MAX_REDIRECTS + 1):
                    response = await self._probe_single_url(client, current_url)
                    if response.status_code in {301, 302, 303, 307, 308}:
                        location = response.headers.get("location")
                        if not location:
                            return RadioValidateResponse(
                                valid=False,
                                status_code=response.status_code,
                                error="Weiterleitung ohne Ziel-URL.",
                            )
                        next_url = urljoin(current_url, location)
                        try:
                            current_url = validate_external_stream_url(
                                next_url, resolver=self._url_resolver
                            )
                        except ApiError as exc:
                            return RadioValidateResponse(
                                valid=False,
                                status_code=response.status_code,
                                error=exc.message,
                            )
                        continue

                    ct = response.headers.get("content-type")
                    if response.status_code >= 400:
                        return RadioValidateResponse(
                            valid=False,
                            status_code=response.status_code,
                            content_type=ct,
                            error=f"HTTP {response.status_code}",
                        )
                    if not _is_acceptable_content_type(ct):
                        return RadioValidateResponse(
                            valid=False,
                            status_code=response.status_code,
                            content_type=ct,
                            error=f"Kein Audio-Stream ({ct}).",
                        )
                    return RadioValidateResponse(
                        valid=True,
                        status_code=response.status_code,
                        content_type=ct,
                    )
                return RadioValidateResponse(valid=False, error="Zu viele Weiterleitungen.")
        except httpx.TimeoutException:
            return RadioValidateResponse(valid=False, error="Zeitüberschreitung beim Stream-Test.")
        except Exception as exc:
            logger.warning("Radio probe failed: %s", exc)
            return RadioValidateResponse(valid=False, error=f"Stream nicht erreichbar: {exc}")

    @staticmethod
    async def _probe_single_url(client: httpx.AsyncClient, url: str) -> httpx.Response:
        resp = await client.head(url)
        if resp.status_code in {403, 405, 501}:
            async with client.stream("GET", url, headers={"Range": "bytes=0-0"}) as get_resp:
                return httpx.Response(
                    status_code=get_resp.status_code,
                    headers=get_resp.headers,
                    request=get_resp.request,
                )
        return resp

    async def create_station(self, req: CreateRadioRequest) -> RadioStation:
        clean_url = validate_external_stream_url(req.stream_url, resolver=self._url_resolver)
        existing = self.db.get_radio_by_url(clean_url)
        if existing:
            raise ApiError(
                400, "VALIDATION_ERROR", "Sender mit dieser Stream-URL existiert bereits."
            )

        last_ok: bool | None = None
        last_error: str | None = None
        content_type: str | None = None
        if req.validate_stream:
            probe = await self.validate_stream(clean_url)
            last_ok = probe.valid
            last_error = probe.error
            content_type = probe.content_type
            if not probe.valid:
                raise ApiError(
                    400,
                    "INVALID_STREAM_URL",
                    probe.error or "Stream-URL ist ungültig oder nicht erreichbar.",
                )

        row = self.db.create_radio_station(
            {
                "name": req.name.strip(),
                "stream_url": clean_url,
                "logo_url": wrap_artwork_url(req.logo_url),
                "genre": req.genre,
                "source": "custom",
                "last_ok": last_ok,
                "last_error": last_error,
                "content_type": content_type,
            }
        )
        return RadioStation(**row)

    async def update_station(self, station_id: str, req: UpdateRadioRequest) -> RadioStation:
        updates: dict[str, Any] = {}
        if req.name is not None:
            updates["name"] = req.name.strip()
        if req.stream_url is not None:
            updates["stream_url"] = validate_external_stream_url(
                req.stream_url, resolver=self._url_resolver
            )
        if req.logo_url is not None:
            updates["logo_url"] = wrap_artwork_url(req.logo_url)
        if req.genre is not None:
            updates["genre"] = req.genre
        row = self.db.update_radio_station(station_id, updates)
        if not row:
            raise ApiError(404, "NOT_FOUND", f"Radiosender nicht gefunden: {station_id}")
        return RadioStation(**row)

    def delete_station(self, station_id: str) -> None:
        if not self.db.delete_radio_station(station_id):
            raise ApiError(404, "NOT_FOUND", f"Radiosender nicht gefunden: {station_id}")

    async def play_radio(self, req: RadioPlayRequest) -> PlayResult:
        meta: str | None = None
        logo_url: str | None = None
        if req.station_id:
            station = self.db.get_radio_station(req.station_id)
            if not station:
                raise ApiError(404, "NOT_FOUND", f"Radiosender nicht gefunden: {req.station_id}")
            uri = station["stream_url"]
            name = req.name or station["name"]
            logo_url = station.get("logo_url")
            # Preserve Sonos DIDL metadata for imported TuneIn favorites when available
            if uri.lower().startswith(("x-sonosapi-stream:", "x-rincon-mp3radio:")):
                try:
                    favs = await self.sonos.list_sonos_favorites()
                    matched = next((f for f in favs if f.uri == uri), None)
                    if matched:
                        meta = matched.meta
                except Exception:
                    meta = None
        elif req.stream_url:
            uri = validate_external_stream_url(req.stream_url, resolver=self._url_resolver)
            name = req.name or uri
        else:
            raise ApiError(422, "VALIDATION_ERROR", "Entweder station_id oder stream_url angeben.")

        result = await self.sonos.play_uri_or_container(
            req.device_id,
            uri=uri,
            title=name,
            meta=meta,
            kind="stream",
        )
        self.db.add_recent_play(
            title=name,
            subtitle="Radio",
            kind="radio",
            service="radio",
            item_id=req.station_id,
            item_type="stream",
            uri=uri,
            album_art_url=logo_url,
        )
        return result

    async def import_sonos_tunein(self) -> RadioImportResponse:
        favs = await self.sonos.list_sonos_favorites()
        imported = 0
        skipped = 0
        for fav in favs:
            if not fav.playable or not fav.uri:
                continue
            is_radio = fav.kind == "stream" or fav.service == "tunein"
            if not is_radio:
                continue
            if self.db.get_radio_by_url(fav.uri):
                skipped += 1
                continue
            self.db.create_radio_station(
                {
                    "name": fav.title,
                    "stream_url": fav.uri,
                    "logo_url": fav.album_art_url,
                    "genre": "Radio",
                    "source": "sonos_tunein" if fav.service == "tunein" else "sonos",
                    "last_ok": None,
                    "last_error": None,
                    "content_type": None,
                }
            )
            imported += 1
        return RadioImportResponse(
            imported=imported,
            skipped=skipped,
            stations=self.list_stations(),
        )
