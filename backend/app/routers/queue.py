"""Queue inspection, mutation, reordering, and playlist save endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends, Query

from app.deps import AppContainer, get_container, require_auth
from app.models import (
    DeviceStatus,
    OkResponse,
    QueueAddRequest,
    QueueMutationResponse,
    QueuePlayRequest,
    QueueReorderRequest,
    QueueResponse,
    QueueSaveRequest,
    QueueSaveResponse,
)

router = APIRouter(
    prefix="/api/v1/devices/{device_id}/queue",
    tags=["queue"],
    dependencies=[Depends(require_auth)],
)


@router.get("", response_model=QueueResponse)
async def get_queue(
    device_id: str,
    start: int = Query(default=0, ge=0),
    count: int = Query(default=100, ge=1, le=500),
    container: AppContainer = Depends(get_container),
) -> QueueResponse:
    return await container.sonos.get_queue(device_id, start=start, count=count)


@router.post("", response_model=QueueMutationResponse)
async def add_to_queue(
    device_id: str,
    body: QueueAddRequest,
    container: AppContainer = Depends(get_container),
) -> QueueMutationResponse:
    res = await container.sonos.add_uri_to_queue(
        device_id,
        uri=body.uri,
        title=body.title,
        artist=body.artist,
        album=body.album,
        album_art_url=body.album_art_url,
        meta=body.meta,
        play_next=body.play_next,
        position=body.position,
    )
    q = await container.sonos.get_queue(device_id, start=0, count=100)
    await container.events.broadcast_queue(q)
    return res


@router.post("/play", response_model=DeviceStatus)
async def play_from_queue(
    device_id: str,
    body: QueuePlayRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.play_from_queue(device_id, body.index)


@router.post("/reorder", response_model=QueueResponse)
async def reorder_queue(
    device_id: str,
    body: QueueReorderRequest,
    container: AppContainer = Depends(get_container),
) -> QueueResponse:
    q = await container.sonos.reorder_queue(device_id, body.from_index, body.to_index)
    await container.events.broadcast_queue(q)
    return q


@router.delete("/{index}", response_model=QueueResponse)
async def remove_from_queue(
    device_id: str,
    index: int,
    container: AppContainer = Depends(get_container),
) -> QueueResponse:
    q = await container.sonos.remove_from_queue(device_id, index)
    await container.events.broadcast_queue(q)
    return q


@router.delete("", response_model=OkResponse)
async def clear_queue(
    device_id: str,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    await container.sonos.clear_queue(device_id)
    q = QueueResponse(device_id=device_id, total=0, items=[])
    await container.events.broadcast_queue(q)
    return OkResponse(ok=True, message="Warteschlange geleert.")


@router.post("/save", response_model=QueueSaveResponse)
async def save_queue(
    device_id: str,
    body: QueueSaveRequest,
    container: AppContainer = Depends(get_container),
) -> QueueSaveResponse:
    return await container.sonos.save_queue(device_id, body.title)
