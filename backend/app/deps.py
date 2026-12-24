"""Shared application state container and FastAPI dependencies."""

from __future__ import annotations

from dataclasses import dataclass
from typing import TYPE_CHECKING

from fastapi import Depends, Request

from app.config import Settings
from app.db import Database
from app.security import SlidingWindowRateLimiter, verify_request_token

if TYPE_CHECKING:
    from app.services.amazon_service import AmazonMusicService
    from app.services.event_hub import EventHub
    from app.services.local_media_service import LocalMediaService
    from app.services.radio_service import RadioService
    from app.services.sonos_manager import SonosManager


@dataclass
class AppContainer:
    settings: Settings
    db: Database
    rate_limiter: SlidingWindowRateLimiter
    sonos: SonosManager
    amazon: AmazonMusicService
    radio: RadioService
    local_media: LocalMediaService
    events: EventHub


def get_container(request: Request) -> AppContainer:
    container = getattr(request.app.state, "container", None)
    if container is None:
        from app.main import build_default_container

        container = build_default_container(request.app.state.settings)
        request.app.state.container = container
    return container


def get_settings(container: AppContainer = Depends(get_container)) -> Settings:
    return container.settings


def require_auth(request: Request, settings: Settings = Depends(get_settings)) -> None:
    verify_request_token(request, settings)
