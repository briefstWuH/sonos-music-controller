"""SSRF-safe artwork proxy and authenticated APK download endpoint."""

from __future__ import annotations

import hashlib
from urllib.parse import urljoin

import httpx
from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import FileResponse

from app.deps import AppContainer, get_container, require_auth
from app.errors import ApiError
from app.security import validate_artwork_url

router = APIRouter(tags=["media-proxy"])

_MAX_ARTWORK_BYTES = 10 * 1024 * 1024
_MAX_REDIRECTS = 3


@router.get("/api/v1/artwork", dependencies=[Depends(require_auth)])
async def proxy_artwork(
    url: str = Query(min_length=1, max_length=2048),
    container: AppContainer = Depends(get_container),
) -> Response:
    allowed_ips = container.sonos.get_known_speaker_ips()
    allowed_hosts = container.settings.allowed_artwork_hosts
    current_url, _ = validate_artwork_url(
        url,
        allowed_speaker_ips=allowed_ips,
        allowed_hosts=allowed_hosts,
    )

    try:
        async with httpx.AsyncClient(
            timeout=httpx.Timeout(5.0),
            follow_redirects=False,
            headers={"User-Agent": "SonosMusicController/1.0"},
        ) as client:
            for _ in range(_MAX_REDIRECTS + 1):
                async with client.stream("GET", current_url) as resp:
                    if resp.status_code in {301, 302, 303, 307, 308}:
                        location = resp.headers.get("location")
                        if not location:
                            raise ApiError(502, "UPNP_ERROR", "Cover-Weiterleitung ohne Ziel.")
                        next_url = urljoin(current_url, location)
                        current_url, _ = validate_artwork_url(
                            next_url,
                            allowed_speaker_ips=allowed_ips,
                            allowed_hosts=allowed_hosts,
                        )
                        continue

                    if resp.status_code >= 400:
                        raise ApiError(404, "NOT_FOUND", "Cover konnte nicht geladen werden.")

                    content_type = resp.headers.get("content-type", "image/jpeg")
                    base_ct = content_type.split(";", 1)[0].strip().lower()
                    if not base_ct.startswith("image/"):
                        raise ApiError(400, "VALIDATION_ERROR", "Ziel-URL liefert kein Bild.")

                    chunks: list[bytes] = []
                    total = 0
                    async for chunk in resp.aiter_bytes():
                        total += len(chunk)
                        if total > _MAX_ARTWORK_BYTES:
                            raise ApiError(400, "VALIDATION_ERROR", "Cover-Datei zu groß.")
                        chunks.append(chunk)
                    return Response(
                        content=b"".join(chunks),
                        media_type=base_ct,
                        headers={
                            "Cache-Control": "private, max-age=3600",
                            "X-Content-Type-Options": "nosniff",
                        },
                    )
            raise ApiError(502, "UPNP_ERROR", "Zu viele Weiterleitungen beim Cover-Abruf.")
    except ApiError:
        raise
    except httpx.TimeoutException as exc:
        raise ApiError(503, "DEVICE_UNREACHABLE", "Zeitüberschreitung beim Cover-Abruf.") from exc
    except Exception as exc:
        raise ApiError(
            502, "UPNP_ERROR", f"Cover-Abruf fehlgeschlagen: {type(exc).__name__}"
        ) from exc


@router.get("/downloads/sonos-music-controller.apk", dependencies=[Depends(require_auth)])
async def download_apk(container: AppContainer = Depends(get_container)) -> FileResponse:
    apk_path = container.settings.SONOS_APK_PATH
    if not apk_path.exists() or not apk_path.is_file():
        raise ApiError(404, "NOT_FOUND", "APK-Datei wurde noch nicht bereitgestellt.")
    digest = hashlib.sha256()
    with apk_path.open("rb") as handle:
        for block in iter(lambda: handle.read(65536), b""):
            digest.update(block)
    sha256_hex = digest.hexdigest()
    return FileResponse(
        path=str(apk_path),
        media_type="application/vnd.android.package-archive",
        filename="sonos-music-controller.apk",
        headers={
            "X-APK-SHA256": sha256_hex,
            "X-Content-Type-Options": "nosniff",
        },
    )
