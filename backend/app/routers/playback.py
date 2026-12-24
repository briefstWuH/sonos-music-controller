"""Playback transport, volume, mute, play mode, and sleep timer endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends

from app.deps import AppContainer, get_container, require_auth
from app.models import (
    DeviceStatus,
    ModeRequest,
    MuteRequest,
    SeekRequest,
    SleepTimerRequest,
    VolumeRequest,
)

router = APIRouter(
    prefix="/api/v1/devices/{device_id}",
    tags=["playback"],
    dependencies=[Depends(require_auth)],
)


@router.post("/play", response_model=DeviceStatus)
async def play(device_id: str, container: AppContainer = Depends(get_container)) -> DeviceStatus:
    return await container.sonos.play(device_id)


@router.post("/pause", response_model=DeviceStatus)
async def pause(device_id: str, container: AppContainer = Depends(get_container)) -> DeviceStatus:
    return await container.sonos.pause(device_id)


@router.post("/stop", response_model=DeviceStatus)
async def stop(device_id: str, container: AppContainer = Depends(get_container)) -> DeviceStatus:
    return await container.sonos.stop(device_id)


@router.post("/next", response_model=DeviceStatus)
async def next_track(
    device_id: str, container: AppContainer = Depends(get_container)
) -> DeviceStatus:
    return await container.sonos.next_track(device_id)


@router.post("/previous", response_model=DeviceStatus)
async def previous_track(
    device_id: str, container: AppContainer = Depends(get_container)
) -> DeviceStatus:
    return await container.sonos.previous_track(device_id)


@router.post("/seek", response_model=DeviceStatus)
async def seek(
    device_id: str,
    body: SeekRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.seek(device_id, body.position_seconds)


@router.put("/volume", response_model=DeviceStatus)
async def set_volume(
    device_id: str,
    body: VolumeRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.set_volume(device_id, volume=body.volume, delta=body.delta)


@router.put("/mute", response_model=DeviceStatus)
async def set_mute(
    device_id: str,
    body: MuteRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.set_mute(device_id, body.mute)


@router.put("/mode", response_model=DeviceStatus)
async def set_mode(
    device_id: str,
    body: ModeRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.set_mode(
        device_id, shuffle=body.shuffle, repeat=body.repeat, crossfade=body.crossfade
    )


@router.put("/sleep-timer", response_model=DeviceStatus)
async def set_sleep_timer(
    device_id: str,
    body: SleepTimerRequest,
    container: AppContainer = Depends(get_container),
) -> DeviceStatus:
    return await container.sonos.set_sleep_timer(device_id, body.seconds)
