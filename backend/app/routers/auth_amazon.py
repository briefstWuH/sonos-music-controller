"""Amazon Music AppLink authentication lifecycle endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends

from app.deps import AppContainer, get_container, require_auth
from app.models import AmazonAuthBeginResponse, AmazonAuthStatus, OkResponse

router = APIRouter(
    prefix="/api/v1/auth/amazon",
    tags=["auth"],
    dependencies=[Depends(require_auth)],
)


@router.get("/status", response_model=AmazonAuthStatus)
async def amazon_status(container: AppContainer = Depends(get_container)) -> AmazonAuthStatus:
    return await container.amazon.get_auth_status()


@router.post("/begin", response_model=AmazonAuthBeginResponse)
async def amazon_begin(
    container: AppContainer = Depends(get_container),
) -> AmazonAuthBeginResponse:
    return await container.amazon.begin_auth()


@router.post("/complete", response_model=AmazonAuthStatus)
async def amazon_complete(container: AppContainer = Depends(get_container)) -> AmazonAuthStatus:
    return await container.amazon.complete_auth()


@router.post("/logout", response_model=OkResponse)
async def amazon_logout(container: AppContainer = Depends(get_container)) -> OkResponse:
    await container.amazon.logout()
    return OkResponse(ok=True, message="Von Amazon Music abgemeldet.")
