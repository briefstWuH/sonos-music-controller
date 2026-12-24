"""Device discovery, manual device CRUD, status, sound settings, and group management."""

from __future__ import annotations

from fastapi import APIRouter, Depends

from app.deps import AppContainer, get_container, require_auth
from app.errors import ApiError
from app.models import (
    CreateGroupRequest,
    DeviceInfo,
    DeviceListResponse,
    DeviceStatus,
    GroupVolumeRequest,
    ManualDeviceRequest,
    MuteRequest,
    OkResponse,
    SoundSettings,
    SoundUpdateRequest,
    SpeakerGroup,
)

router = APIRouter(prefix="/api/v1", tags=["devices"], dependencies=[Depends(require_auth)])


@router.get("/devices", response_model=DeviceListResponse)
async def list_devices(container: AppContainer = Depends(get_container)) -> DeviceListResponse:
    return await container.sonos.list_devices()


@router.post("/devices/discover", response_model=DeviceListResponse)
async def discover_devices(container: AppContainer = Depends(get_container)) -> DeviceListResponse:
    result = await container.sonos.discover_devices()
    await container.events.broadcast_devices(result)
    return result


@router.post("/devices/manual", response_model=DeviceInfo)
async def add_manual_device(
    body: ManualDeviceRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceInfo:
    dev = await container.sonos.add_manual_device(body.ip_address, body.room_name)
    await container.events.broadcast_devices(await container.sonos.list_devices())
    return dev


@router.delete("/devices/manual/{device_id}", response_model=OkResponse)
async def delete_manual_device(
    device_id: str,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    deleted = await container.sonos.delete_manual_device(device_id)
    if not deleted:
        raise ApiError(404, "NOT_FOUND", f"Manuelles Gerät nicht gefunden: {device_id}")
    await container.events.broadcast_devices(await container.sonos.list_devices())
    return OkResponse(ok=True, message="Manuelles Gerät entfernt.")


@router.get("/devices/{device_id}/status", response_model=DeviceStatus)
async def get_device_status(
    device_id: str,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.get_status(device_id)


@router.get("/devices/{device_id}/sound", response_model=SoundSettings)
async def get_device_sound(
    device_id: str,
    container: AppContainer = Depends(get_container),
) -> SoundSettings:
    return await container.sonos.get_sound(device_id)


@router.put("/devices/{device_id}/sound", response_model=SoundSettings)
async def update_device_sound(
    device_id: str,
    body: SoundUpdateRequest,
    container: AppContainer = Depends(get_container),
) -> SoundSettings:
    return await container.sonos.update_sound(
        device_id,
        bass=body.bass,
        treble=body.treble,
        loudness=body.loudness,
        balance=body.balance,
    )


@router.post("/groups", response_model=SpeakerGroup)
async def create_group(
    body: CreateGroupRequest,
    container: AppContainer = Depends(get_container),
) -> SpeakerGroup:
    grp = await container.sonos.create_group(body.coordinator_id, body.member_ids)
    await container.events.broadcast_devices(await container.sonos.list_devices())
    return grp


@router.post("/groups/{coordinator_id}/members/{device_id}/remove", response_model=OkResponse)
async def remove_group_member(
    coordinator_id: str,
    device_id: str,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    await container.sonos.remove_group_member(coordinator_id, device_id)
    await container.events.broadcast_devices(await container.sonos.list_devices())
    return OkResponse(ok=True, message="Gerät aus Gruppe entfernt.")


@router.put("/groups/{coordinator_id}/volume", response_model=OkResponse)
async def set_group_volume(
    coordinator_id: str,
    body: GroupVolumeRequest,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    await container.sonos.set_group_volume(coordinator_id, body.volume)
    return OkResponse(ok=True)


@router.put("/groups/{coordinator_id}/mute", response_model=OkResponse)
async def set_group_mute(
    coordinator_id: str,
    body: MuteRequest,
    container: AppContainer = Depends(get_container),
) -> OkResponse:
    await container.sonos.set_group_mute(coordinator_id, body.mute)
    return OkResponse(ok=True)
