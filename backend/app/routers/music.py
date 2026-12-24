"""Music services listing, search, browse, and playback endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends, Query

from app.deps import AppContainer, get_container, require_auth
from app.models import (
    MusicListResponse,
    MusicPlayRequest,
    MusicServicesResponse,
    PlayResult,
)

router = APIRouter(
    prefix="/api/v1/music",
    tags=["music"],
    dependencies=[Depends(require_auth)],
)


@router.get("/services", response_model=MusicServicesResponse)
async def list_services(
    container: AppContainer = Depends(get_container),
) -> MusicServicesResponse:
    services = await container.amazon.list_services()
    return MusicServicesResponse(services=services)


@router.get("/search", response_model=MusicListResponse)
async def search_music(
    q: str = Query(min_length=1, max_length=200),
    category: str = Query(default="all", max_length=50),
    index: int = Query(default=0, ge=0),
    count: int = Query(default=30, ge=1, le=100),
    service: str = Query(default="amazon", max_length=50),
    container: AppContainer = Depends(get_container),
) -> MusicListResponse:
    return await container.amazon.search(
        query=q, category=category, index=index, count=count, service=service
    )


@router.get("/browse", response_model=MusicListResponse)
async def browse_music(
    item_id: str = Query(default="root", max_length=500),
    index: int = Query(default=0, ge=0),
    count: int = Query(default=50, ge=1, le=100),
    service: str = Query(default="amazon", max_length=50),
    container: AppContainer = Depends(get_container),
) -> MusicListResponse:
    return await container.amazon.browse(item_id=item_id, index=index, count=count, service=service)


@router.post("/play", response_model=PlayResult)
async def play_music(
    body: MusicPlayRequest,
    container: AppContainer = Depends(get_container),
) -> PlayResult:
    return await container.amazon.play_item(body)
