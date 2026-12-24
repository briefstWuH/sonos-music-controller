"""Sonos favorites, custom favorites CRUD, favorite playback, and recent plays."""

from __future__ import annotations

from fastapi import APIRouter, Depends, Query

from app.deps import AppContainer, get_container, require_auth
from app.errors import ApiError
from app.models import (
    CreateFavoriteRequest,
    FavoriteItem,
    FavoritesResponse,
    MusicPlayRequest,
    OkResponse,
    PlayFavoriteRequest,
    PlayResult,
    RecentPlayItem,
    RecentPlaysResponse,
    UpdateFavoriteRequest,
)
from app.security import wrap_artwork_url

router = APIRouter(
    prefix="/api/v1",
    tags=["favorites"],
    dependencies=[Depends(require_auth)],
)


@router.get("/favorites", response_model=FavoritesResponse)
async def list_favorites(container: AppContainer = Depends(get_container)) -> FavoritesResponse:
    try:
        sonos_favs = await container.sonos.list_sonos_favorites()
    except ApiError:
        sonos_favs = []
    custom_favs = [FavoriteItem(**row) for row in container.db.list_custom_favorites()]
    return FavoritesResponse(sonos_favorites=sonos_favs, custom_favorites=custom_favs)


@router.post("/favorites", response_model=FavoriteItem)
async def create_favorite(
    body: CreateFavoriteRequest,
    container: AppContainer = Depends(get_container),
) -> FavoriteItem:
    data = body.model_dump()
    if data.get("album_art_url"):
        data["album_art_url"] = wrap_artwork_url(data["album_art_url"])
    row = container.db.create_custom_favorite(data)
    return FavoriteItem(**row)


@router.put("/favorites/{fav_id}", response_model=FavoriteItem)
async def update_favorite(
    fav_id: str,
    body: UpdateFavoriteRequest,
    container: AppContainer = Depends(get_container),
) -> FavoriteItem:
    updates = body.model_dump(exclude_unset=True)
    if "album_art_url" in updates and updates["album_art_url"] is not None:
        updates["album_art_url"] = wrap_artwork_url(updates["album_art_url"])
    row = container.db.update_custom_favorite(fav_id, updates)
    if not row:
        raise ApiError(404, "NOT_FOUND", f"Favorit nicht gefunden: {fav_id}")
    return FavoriteItem(**row)


@router.delete("/favorites/{fav_id}", response_model=OkResponse)
async def delete_favorite(
    fav_id: str,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    if not container.db.delete_custom_favorite(fav_id):
        raise ApiError(404, "NOT_FOUND", f"Favorit nicht gefunden: {fav_id}")
    return OkResponse(ok=True, message="Favorit entfernt.")


@router.post("/favorites/play", response_model=PlayResult)
async def play_favorite(
    body: PlayFavoriteRequest,
    container: AppContainer = Depends(get_container),
) -> PlayResult:
    if body.source == "sonos":
        sonos_favs = await container.sonos.list_sonos_favorites()
        fav = next((f for f in sonos_favs if f.id == body.favorite_id), None)
        if fav is None:
            raise ApiError(404, "NOT_FOUND", f"Sonos-Favorit nicht gefunden: {body.favorite_id}")
    else:
        raw = container.db.get_custom_favorite(body.favorite_id)
        if raw is None:
            raise ApiError(404, "NOT_FOUND", f"Favorit nicht gefunden: {body.favorite_id}")
        fav = FavoriteItem(**raw)

    if not fav.playable:
        raise ApiError(400, "NOT_SUPPORTED", f"Favorit ist nicht direkt abspielbar: {fav.title}")

    # Amazon Music custom favorites use stable SMAPI item IDs
    if fav.service == "amazon" and fav.item_id and not fav.uri:
        item_type = fav.item_type or "playlist"
        allowed_types = {
            "track",
            "album",
            "playlist",
            "artist",
            "podcast",
            "episode",
            "container",
            "stream",
        }
        safe_type = item_type if item_type in allowed_types else "container"
        return await container.amazon.play_item(
            MusicPlayRequest(
                device_id=body.device_id,
                service="amazon",
                item_id=fav.item_id,
                item_type=safe_type,  # type: ignore[arg-type]
                title=fav.title,
                album_art_url=fav.album_art_url,
                action="play_now",
            )
        )

    result = await container.sonos.play_uri_or_container(
        body.device_id,
        uri=fav.uri or "",
        title=fav.title,
        meta=fav.meta,
        kind=fav.kind,
        replace_queue=(fav.kind == "container"),
    )
    container.db.add_recent_play(
        title=fav.title,
        subtitle=fav.subtitle or fav.service,
        kind=fav.kind,
        service=fav.service,
        item_id=fav.item_id or fav.id,
        item_type=fav.item_type,
        uri=fav.uri,
        album_art_url=fav.album_art_url,
    )
    return result


@router.get("/recent", response_model=RecentPlaysResponse)
async def list_recent(
    limit: int = Query(default=20, ge=1, le=100),
    container: AppContainer = Depends(get_container),
) -> RecentPlaysResponse:
    rows = container.db.list_recent_plays(limit=limit)
    return RecentPlaysResponse(items=[RecentPlayItem(**row) for row in rows])
