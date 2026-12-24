"""Local media indexing, cover art, playback, and HMAC-signed Range streaming endpoints."""

from __future__ import annotations

from collections.abc import Iterator
from pathlib import Path

from fastapi import APIRouter, Depends, Header, Query, Response
from fastapi.responses import StreamingResponse

from app.deps import AppContainer, get_container, require_auth
from app.errors import ApiError
from app.models import (
    LocalMediaListResponse,
    LocalMediaPlayRequest,
    LocalMediaScanResponse,
    PlayResult,
)
from app.security import verify_media_signature
from app.services.local_media_service import parse_byte_range

router = APIRouter(prefix="/api/v1/local-media", tags=["local-media"])

_CHUNK_SIZE = 65536


def _iter_file_range(path: Path, start: int, end: int) -> Iterator[bytes]:
    remaining = end - start + 1
    with path.open("rb") as handle:
        handle.seek(start)
        while remaining > 0:
            chunk = handle.read(min(_CHUNK_SIZE, remaining))
            if not chunk:
                break
            remaining -= len(chunk)
            yield chunk


@router.get("", response_model=LocalMediaListResponse, dependencies=[Depends(require_auth)])
async def list_local_media(
    q: str = Query(default="", max_length=200),
    index: int = Query(default=0, ge=0),
    count: int = Query(default=100, ge=1, le=500),
    container: AppContainer = Depends(get_container),
) -> LocalMediaListResponse:
    return await container.local_media.list_tracks(query=q, index=index, count=count)


@router.post("/scan", response_model=LocalMediaScanResponse, dependencies=[Depends(require_auth)])
async def scan_local_media(
    container: AppContainer = Depends(get_container),
) -> LocalMediaScanResponse:
    return await container.local_media.scan()


@router.post("/play", response_model=PlayResult, dependencies=[Depends(require_auth)])
async def play_local_media(
    body: LocalMediaPlayRequest,
    container: AppContainer = Depends(get_container),
) -> PlayResult:
    return await container.local_media.play_track(
        device_id=body.device_id, track_id=body.track_id, action=body.action
    )


@router.get("/cover/{track_id}", dependencies=[Depends(require_auth)])
async def get_local_cover(
    track_id: str,
    container: AppContainer = Depends(get_container),
) -> Response:
    data, mime = await container.local_media.get_cover(track_id)
    return Response(
        content=data,
        media_type=mime,
        headers={
            "Cache-Control": "private, max-age=3600",
            "X-Content-Type-Options": "nosniff",
        },
    )


@router.get("/stream/{track_id}")
async def stream_local_media(
    track_id: str,
    exp: int | None = Query(default=None),
    sig: str | None = Query(default=None),
    range_header: str | None = Header(default=None, alias="Range"),
    container: AppContainer = Depends(get_container),
) -> StreamingResponse:
    """HMAC-signed audio stream with HTTP Range support for Sonos speakers."""
    if not verify_media_signature(track_id, exp, sig, container.settings):
        raise ApiError(401, "UNAUTHORIZED", "Ungültige oder abgelaufene Stream-Signatur.")

    track = container.local_media.get_track(track_id)
    file_size = track.path.stat().st_size
    byte_range = parse_byte_range(range_header, file_size)

    if byte_range is not None:
        start, end = byte_range
        content_length = end - start + 1
        headers = {
            "Accept-Ranges": "bytes",
            "Content-Range": f"bytes {start}-{end}/{file_size}",
            "Content-Length": str(content_length),
            "X-Content-Type-Options": "nosniff",
        }
        return StreamingResponse(
            _iter_file_range(track.path, start, end),
            status_code=206,
            media_type=track.media_type,
            headers=headers,
        )

    headers = {
        "Accept-Ranges": "bytes",
        "Content-Length": str(file_size),
        "X-Content-Type-Options": "nosniff",
    }
    return StreamingResponse(
        _iter_file_range(track.path, 0, max(0, file_size - 1)),
        status_code=200,
        media_type=track.media_type,
        headers=headers,
    )
