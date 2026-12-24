"""Public health endpoint."""

from __future__ import annotations

import soco
from fastapi import APIRouter, Depends

from app.deps import AppContainer, get_container
from app.models import HealthResponse

router = APIRouter(tags=["health"])


@router.get("/api/v1/health", response_model=HealthResponse)
async def get_health(container: AppContainer = Depends(get_container)) -> HealthResponse:
    return HealthResponse(
        status="ok",
        version=container.settings.APP_VERSION,
        soco_version=soco.__version__,
        amazon_authenticated=container.amazon.is_authenticated_quick(),
        devices_known=container.sonos.get_known_device_count(),
        upnp_events_active=container.events.upnp_events_active,
    )
