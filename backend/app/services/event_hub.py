"""WebSocket EventHub with UPnP event subscription thread and adaptive polling fallback."""

from __future__ import annotations

import asyncio
import logging
import queue
import threading
import time
from typing import Any

from fastapi import WebSocket
from soco.events import event_listener

from app.config import Settings
from app.models import DeviceListResponse, DeviceStatus, QueueResponse
from app.services.sonos_manager import SonosManager

logger = logging.getLogger(__name__)


class _ClientConnection:
    def __init__(self, websocket: WebSocket) -> None:
        self.websocket = websocket
        self.subscribed_devices: set[str] = set()


class EventHub:
    """Broadcasts status_update, devices_update, queue_update, and ping frames over WebSocket."""

    def __init__(self, settings: Settings, sonos: SonosManager) -> None:
        self.settings = settings
        self.sonos = sonos
        self._loop: asyncio.AbstractEventLoop | None = None
        self._clients: list[_ClientConnection] = []
        self._clients_lock = threading.Lock()
        self._stop_event = threading.Event()
        self._upnp_thread: threading.Thread | None = None
        self._poll_task: asyncio.Task[None] | None = None
        self._ping_task: asyncio.Task[None] | None = None
        self._upnp_active = False
        self._subscriptions: list[Any] = []
        self._sub_lock = threading.Lock()

    @property
    def upnp_events_active(self) -> bool:
        return self._upnp_active

    async def start(self) -> None:
        self._loop = asyncio.get_running_loop()
        self._stop_event.clear()
        self.sonos.set_status_callback(self.publish_status_from_sync)

        if self.settings.SONOS_ENABLE_UPNP_EVENTS:
            self._upnp_thread = threading.Thread(
                target=self._run_upnp_loop,
                name="sonos-upnp-events",
                daemon=True,
            )
            self._upnp_thread.start()

        if self.settings.SONOS_ENABLE_BACKGROUND_POLLING:
            self._poll_task = asyncio.create_task(self._adaptive_poll_loop())
            self._ping_task = asyncio.create_task(self._ping_loop())

    async def stop(self) -> None:
        self._stop_event.set()
        for task in (self._poll_task, self._ping_task):
            if task is not None:
                task.cancel()
                try:
                    await task
                except asyncio.CancelledError:
                    pass
        self._poll_task = None
        self._ping_task = None

        await asyncio.to_thread(self._cleanup_upnp_subscriptions)
        if self._upnp_thread is not None and self._upnp_thread.is_alive():
            self._upnp_thread.join(timeout=2.0)
        self._upnp_thread = None

    def _cleanup_upnp_subscriptions(self) -> None:
        with self._sub_lock:
            subs = list(self._subscriptions)
            self._subscriptions.clear()
        self._upnp_active = False
        for sub in subs:
            try:
                sub.unsubscribe()
            except Exception:
                pass
        try:
            if getattr(event_listener, "is_running", False):
                event_listener.stop()
        except Exception as exc:
            logger.debug("event_listener.stop() ignored error: %s", exc)

    def _run_upnp_loop(self) -> None:
        while not self._stop_event.is_set():
            ev_queue: queue.Queue[Any] = queue.Queue()
            try:
                sp = self.sonos.get_cached_speaker_sync()
                if sp is None:
                    self._upnp_active = False
                    self._stop_event.wait(10.0)
                    continue

                uid = str(getattr(sp, "uid", sp.ip_address))
                sub_av = sp.avTransport.subscribe(
                    requested_timeout=300, auto_renew=True, event_queue=ev_queue, strict=False
                )
                sub_rc = sp.renderingControl.subscribe(
                    requested_timeout=300, auto_renew=True, event_queue=ev_queue, strict=False
                )
                with self._sub_lock:
                    self._subscriptions = [sub_av, sub_rc]
                self._upnp_active = True
                logger.info("UPnP event subscriptions active for %s", uid)

                while not self._stop_event.is_set():
                    try:
                        _event = ev_queue.get(timeout=2.0)
                    except queue.Empty:
                        continue
                    try:
                        status = self.sonos.read_status_sync_safe(sp, uid)
                        self.publish_status_from_sync(status)
                    except Exception as exc:
                        logger.debug("Status refresh after UPnP event failed: %s", exc)
            except Exception as exc:
                self._upnp_active = False
                logger.warning(
                    "UPnP event subscription unavailable, using polling fallback: %s", exc
                )
                self._cleanup_upnp_subscriptions()
                self._stop_event.wait(30.0)
            else:
                self._cleanup_upnp_subscriptions()

    async def _ping_loop(self) -> None:
        while not self._stop_event.is_set():
            await asyncio.sleep(25.0)
            await self.broadcast({"type": "ping", "ts": int(time.time())})

    async def _adaptive_poll_loop(self) -> None:
        interval = 10.0
        while not self._stop_event.is_set():
            await asyncio.sleep(interval)
            with self._clients_lock:
                has_clients = bool(self._clients)
            if not has_clients:
                interval = 10.0
                continue
            try:
                dev_list = await self.sonos.list_devices()
                online = [d for d in dev_list.devices if d.online]
                if not online:
                    interval = 30.0
                    continue
                any_playing = False
                for dev in online:
                    try:
                        status = await self.sonos.get_status(dev.id)
                        await self.broadcast_status(status)
                        if status.transport_state == "PLAYING":
                            any_playing = True
                    except Exception:
                        interval = 30.0
                interval = 2.0 if any_playing else 10.0
            except Exception as exc:
                logger.debug("Adaptive polling error: %s", exc)
                interval = 30.0

    async def connect(self, websocket: WebSocket) -> _ClientConnection:
        await websocket.accept()
        conn = _ClientConnection(websocket)
        with self._clients_lock:
            self._clients.append(conn)
        return conn

    def disconnect(self, conn: _ClientConnection) -> None:
        with self._clients_lock:
            if conn in self._clients:
                self._clients.remove(conn)

    def subscribe_device(self, conn: _ClientConnection, device_id: str) -> None:
        if device_id:
            conn.subscribed_devices.add(device_id)

    def publish_status_from_sync(self, status: DeviceStatus) -> None:
        if self._loop is None or self._loop.is_closed():
            return
        asyncio.run_coroutine_threadsafe(self.broadcast_status(status), self._loop)

    async def broadcast_status(self, status: DeviceStatus) -> None:
        frame = {
            "type": "status_update",
            "device_id": status.device_id,
            "data": status.model_dump(mode="json"),
        }
        await self.broadcast(frame, device_id=status.device_id)

    async def broadcast_devices(self, devices: DeviceListResponse) -> None:
        await self.broadcast({"type": "devices_update", "data": devices.model_dump(mode="json")})

    async def broadcast_queue(self, queue_resp: QueueResponse) -> None:
        await self.broadcast(
            {
                "type": "queue_update",
                "device_id": queue_resp.device_id,
                "data": queue_resp.model_dump(mode="json"),
            },
            device_id=queue_resp.device_id,
        )

    async def broadcast(self, payload: dict[str, Any], device_id: str | None = None) -> None:
        with self._clients_lock:
            targets = list(self._clients)
        stale: list[_ClientConnection] = []
        for conn in targets:
            if device_id and conn.subscribed_devices and device_id not in conn.subscribed_devices:
                continue
            try:
                await conn.websocket.send_json(payload)
            except Exception:
                stale.append(conn)
        for conn in stale:
            self.disconnect(conn)
