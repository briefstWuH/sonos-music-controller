"""FastAPI application factory for Sonos Music Controller backend."""

from __future__ import annotations

import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request, Response

from app.config import Settings
from app.db import Database
from app.deps import AppContainer
from app.errors import error_response, register_exception_handlers
from app.logging_config import configure_logging
from app.routers import (
    auth_amazon,
    devices,
    favorites,
    health,
    local_media,
    media_proxy,
    music,
    playback,
    queue,
    radio,
    ws,
)
from app.security import SlidingWindowRateLimiter
from app.services.amazon_service import AmazonMusicService
from app.services.event_hub import EventHub
from app.services.local_media_service import LocalMediaService
from app.services.radio_service import RadioService
from app.services.sonos_manager import SonosManager

logger = logging.getLogger(__name__)


def build_default_container(settings: Settings) -> AppContainer:
    db = Database(settings.SONOS_DB_PATH)
    limiter = SlidingWindowRateLimiter(
        max_requests=settings.SONOS_RATE_LIMIT_REQUESTS,
        window_seconds=settings.SONOS_RATE_LIMIT_WINDOW_SECONDS,
    )
    sonos = SonosManager(settings, db)
    amazon = AmazonMusicService(settings, db, sonos)
    radio_svc = RadioService(db, sonos)
    local_svc = LocalMediaService(settings, db, sonos)
    events = EventHub(settings, sonos)
    return AppContainer(
        settings=settings,
        db=db,
        rate_limiter=limiter,
        sonos=sonos,
        amazon=amazon,
        radio=radio_svc,
        local_media=local_svc,
        events=events,
    )


def create_app(
    settings: Settings | None = None,
    container: AppContainer | None = None,
) -> FastAPI:
    cfg = settings or (container.settings if container is not None else Settings())
    configure_logging(cfg.SONOS_LOG_LEVEL)

    def _ensure_container(target_app: FastAPI) -> AppContainer:
        current: AppContainer | None = getattr(target_app.state, "container", None)
        if current is None:
            current = build_default_container(cfg)
            target_app.state.container = current
        return current

    @asynccontextmanager
    async def lifespan(target_app: FastAPI) -> AsyncIterator[None]:
        configure_logging(cfg.SONOS_LOG_LEVEL)
        app_container = _ensure_container(target_app)
        if not app_container.settings.SONOS_API_TOKEN:
            logger.warning(
                "SONOS_API_TOKEN is not set; protected endpoints return HTTP 503 until configured."
            )
        await app_container.events.start()
        try:
            yield
        finally:
            await app_container.events.stop()
            app_container.db.close()

    app = FastAPI(
        title="Sonos Music Controller API",
        version=cfg.APP_VERSION,
        description=(
            "Local LAN API for controlling Sonos speakers, Amazon Music, radio, and local media."
        ),
        lifespan=lifespan,
    )
    app.state.settings = cfg
    app.state.container = container
    register_exception_handlers(app)

    @app.middleware("http")
    async def rate_limit_and_headers(request: Request, call_next) -> Response:  # type: ignore[no-untyped-def]
        path = request.url.path
        if path != "/api/v1/health" and not path.startswith("/api/v1/local-media/stream/"):
            app_container = _ensure_container(app)
            client_ip = request.client.host if request.client else "unknown"
            if not app_container.rate_limiter.allow(client_ip):
                return error_response(429, "RATE_LIMITED", "Zu viele Anfragen. Bitte kurz warten.")
        response = await call_next(request)
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        return response

    app.include_router(health.router)
    app.include_router(devices.router)
    app.include_router(playback.router)
    app.include_router(queue.router)
    app.include_router(auth_amazon.router)
    app.include_router(music.router)
    app.include_router(favorites.router)
    app.include_router(radio.router)
    app.include_router(local_media.router)
    app.include_router(media_proxy.router)
    app.include_router(ws.router)

    return app


app = create_app()
