"""Authenticated WebSocket events endpoint."""

from __future__ import annotations

import time

from fastapi import APIRouter, WebSocket, WebSocketDisconnect

from app.deps import AppContainer
from app.security import verify_websocket_token

router = APIRouter(tags=["events"])


@router.websocket("/api/v1/events")
async def events_websocket(websocket: WebSocket) -> None:
    container: AppContainer | None = getattr(websocket.app.state, "container", None)
    if container is None:
        from app.main import build_default_container

        container = build_default_container(websocket.app.state.settings)
        websocket.app.state.container = container
    if not verify_websocket_token(websocket, container.settings):
        await websocket.close(code=1008, reason="Unauthorized")
        return

    conn = await container.events.connect(websocket)
    try:
        while True:
            msg = await websocket.receive_json()
            if not isinstance(msg, dict):
                continue
            msg_type = msg.get("type")
            if msg_type == "ping":
                await websocket.send_json({"type": "ping", "ts": int(time.time())})
            elif msg_type == "subscribe":
                device_id = msg.get("device_id")
                if isinstance(device_id, str) and device_id.strip():
                    container.events.subscribe_device(conn, device_id.strip())
    except WebSocketDisconnect:
        pass
    except Exception:
        pass
    finally:
        container.events.disconnect(conn)
