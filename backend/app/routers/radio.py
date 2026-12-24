"""Internet radio CRUD, stream validation, playback, and TuneIn import endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends

from app.deps import AppContainer, get_container, require_auth
from app.models import (
    CreateRadioRequest,
    OkResponse,
    PlayResult,
    RadioImportResponse,
    RadioListResponse,
    RadioPlayRequest,
    RadioStation,
    RadioValidateRequest,
    RadioValidateResponse,
    UpdateRadioRequest,
)

router = APIRouter(
    prefix="/api/v1/radio",
    tags=["radio"],
    dependencies=[Depends(require_auth)],
)


@router.get("", response_model=RadioListResponse)
async def list_stations(container: AppContainer = Depends(get_container)) -> RadioListResponse:
    return RadioListResponse(stations=container.radio.list_stations())


@router.post("", response_model=RadioStation)
async def create_station(
    body: CreateRadioRequest,
    container: AppContainer = Depends(get_container),
) -> RadioStation:
    return await container.radio.create_station(body)


@router.put("/{station_id}", response_model=RadioStation)
async def update_station(
    station_id: str,
    body: UpdateRadioRequest,
    container: AppContainer = Depends(get_container),
) -> RadioStation:
    return await container.radio.update_station(station_id, body)


@router.delete("/{station_id}", response_model=OkResponse)
async def delete_station(
    station_id: str,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    container.radio.delete_station(station_id)
    return OkResponse(ok=True, message="Radiosender gelöscht.")


@router.post("/validate", response_model=RadioValidateResponse)
async def validate_station(
    body: RadioValidateRequest,
    container: AppContainer = Depends(get_container),
) -> RadioValidateResponse:
    return await container.radio.validate_stream(body.stream_url)


@router.post("/play", response_model=PlayResult)
async def play_station(
    body: RadioPlayRequest,
    container: AppContainer = Depends(get_container),
) -> PlayResult:
    return await container.radio.play_radio(body)


@router.post("/import-sonos", response_model=RadioImportResponse)
async def import_sonos_radio(
    container: AppContainer = Depends(get_container),
) -> RadioImportResponse:
    return await container.radio.import_sonos_tunein()
