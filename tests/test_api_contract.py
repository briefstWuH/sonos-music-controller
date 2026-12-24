"""Comprehensive mocked API contract tests (never contacts live Sonos speakers)."""

from __future__ import annotations

import hashlib
import io
import math
import struct
import sys
import time
import wave
from pathlib import Path
from types import SimpleNamespace
from typing import Any
from urllib.parse import quote

import httpx
import pytest
import requests
from fastapi.testclient import TestClient
from soco.exceptions import MusicServiceAuthException, SoCoUPnPException
from starlette.websockets import WebSocketDisconnect

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app.config import Settings  # noqa: E402
from app.db import Database  # noqa: E402
from app.deps import AppContainer  # noqa: E402
from app.main import create_app  # noqa: E402
from app.security import SlidingWindowRateLimiter, sign_media_url  # noqa: E402
from app.services.amazon_service import AmazonMusicService  # noqa: E402
from app.services.event_hub import EventHub  # noqa: E402
from app.services.local_media_service import LocalMediaService  # noqa: E402
from app.services.radio_service import RadioService  # noqa: E402
from app.services.sonos_manager import SonosManager  # noqa: E402
from app.services.token_store import EncryptedFileTokenStore  # noqa: E402

TEST_TOKEN = "test-api-token-123456"
AUTH_HEADERS = {"Authorization": f"Bearer {TEST_TOKEN}"}


class FakeAVTransport:
    def __init__(self) -> None:
        self.calls: list[tuple[str, Any]] = []

    def AddURIToQueue(self, args: Any) -> dict[str, Any]:
        self.calls.append(("AddURIToQueue", dict(args)))
        return {"FirstTrackNumberEnqueued": 1, "NewQueueLength": 2}

    def ReorderTracksInQueue(self, args: Any) -> dict[str, Any]:
        self.calls.append(("ReorderTracksInQueue", dict(args)))
        return {}


class FakeQueue(list):
    def __init__(self, items: list[Any], total: int | None = None) -> None:
        super().__init__(items)
        self.total_matches = len(items) if total is None else total


class FakeSpeaker:
    def __init__(
        self, ip: str = "192.168.1.50", uid: str = "RINCON_TEST01", name: str = "Wohnzimmer"
    ) -> None:
        self.ip_address = ip
        self.uid = uid
        self.player_name = name
        self.household_id = "Sonos_HHTEST"
        self.volume = 22
        self.mute = False
        self.bass = 2
        self.treble = -1
        self.loudness = True
        self._balance: tuple[int, int] = (100, 100)
        self.play_mode = "NORMAL"
        self.cross_fade = False
        self.sleep_timer: int | None = None
        self.is_coordinator = True
        self.transport_state = "PLAYING"
        self.queue_cleared = 0
        self.added_items: list[Any] = []
        self.played_uris: list[tuple[str, str, str]] = []
        self.played_indices: list[int] = []
        self.removed_indices: list[int] = []
        self.joined_to: Any = None
        self.unjoined = False
        self.fail_save_queue = False
        self.fail_treble = False
        self.avTransport = FakeAVTransport()
        self.group = SimpleNamespace(
            uid=f"GRP_{uid}",
            coordinator=self,
            members=[self],
            volume=22,
            mute=False,
        )
        self.all_groups = [self.group]
        self.queue_items = [
            SimpleNamespace(
                title="Fröhliche Weihnacht überall",
                creator="Helene Fischer",
                album="Weihnachten",
                album_art_uri="/getaa?s=1&u=track1",
                resources=[
                    SimpleNamespace(uri="x-sonosapi-hls-static:t1?sid=201", duration="0:02:29")
                ],
            ),
            SimpleNamespace(
                title="Stille Nacht",
                creator="Helene Fischer",
                album="Weihnachten",
                album_art_uri="https://m.media-amazon.com/cover2.jpg",
                resources=[
                    SimpleNamespace(uri="x-sonosapi-hls-static:t2?sid=201", duration="0:04:24")
                ],
            ),
        ]
        self.favorites = [
            SimpleNamespace(
                item_id="FV:2/4",
                title="Test Radio FM",
                description="TuneIn",
                album_art_uri="https://cdn-profiles.tunein.com/s24895/images/logod.png",
                resources=[SimpleNamespace(uri="x-sonosapi-stream:s24895?sid=303&flags=8224&sn=1")],
                resource_meta_data="<DIDL-Lite/>",
            ),
            SimpleNamespace(
                item_id="FV:2/3",
                title="Test Spotify Playlist",
                description="Spotify",
                album_art_uri="/getaa?s=1&u=sp1",
                resources=[
                    SimpleNamespace(uri="x-rincon-cpcontainer:1006206cplaylist?sid=2&flags=8300")
                ],
                resource_meta_data="<DIDL-Lite/>",
            ),
            SimpleNamespace(
                item_id="FV:2/6",
                title="Favoriten",
                description="",
                album_art_uri=None,
                resources=[],
                resource_meta_data="",
            ),
        ]
        self.music_library = SimpleNamespace(get_sonos_favorites=lambda: list(self.favorites))

    @property
    def balance(self) -> tuple[int, int]:
        return self._balance

    @balance.setter
    def balance(self, value: tuple[int, int]) -> None:
        self._balance = (int(value[0]), int(value[1]))

    @property
    def treble(self) -> int:
        if self.fail_treble:
            raise SoCoUPnPException("not supported", "501", "UPnP", "")
        return self._treble

    @treble.setter
    def treble(self, value: int) -> None:
        self._treble = int(value)

    def get_speaker_info(self, refresh: bool = False) -> dict[str, Any]:
        return {
            "zone_name": self.player_name,
            "model_name": "Sonos Play:1",
            "model_number": "S1",
            "software_version": "86.12-83150",
            "display_version": "27.5",
        }

    def get_current_transport_info(self) -> dict[str, Any]:
        return {"current_transport_state": self.transport_state}

    def get_current_track_info(self) -> dict[str, Any]:
        return {
            "title": "Fröhliche Weihnacht überall",
            "artist": "Helene Fischer",
            "album": "Weihnachten",
            "album_art": "/getaa?s=1&u=track1",
            "duration": "0:02:29",
            "position": "0:00:30",
            "playlist_position": "1",
            "uri": "x-sonosapi-hls-static:abc?sid=201&flags=40&sn=3",
        }

    def get_sleep_timer(self) -> int | None:
        return self.sleep_timer

    def set_sleep_timer(self, seconds: int | None) -> None:
        self.sleep_timer = seconds

    def play(self) -> None:
        self.transport_state = "PLAYING"

    def pause(self) -> None:
        self.transport_state = "PAUSED_PLAYBACK"

    def stop(self) -> None:
        self.transport_state = "STOPPED"

    def next(self) -> None:
        pass

    def previous(self) -> None:
        pass

    def seek(self, _position: str) -> None:
        pass

    def get_queue(
        self, start: int = 0, max_items: int = 100, full_album_art_uri: bool = False
    ) -> FakeQueue:
        return FakeQueue(self.queue_items[start : start + max_items], total=len(self.queue_items))

    def add_to_queue(self, item: Any, position: int = 0, as_next: bool = False) -> int:
        self.added_items.append((item, as_next))
        return 1

    def play_from_queue(self, index: int, start: bool = True) -> None:
        self.played_indices.append(index)
        self.transport_state = "PLAYING"

    def remove_from_queue(self, index: int) -> None:
        self.removed_indices.append(index)
        if 0 <= index < len(self.queue_items):
            self.queue_items.pop(index)

    def clear_queue(self) -> None:
        self.queue_cleared += 1

    def create_sonos_playlist_from_queue(self, title: str) -> Any:
        if self.fail_save_queue:
            raise SoCoUPnPException("save denied", "800", "UPnP", "")
        return SimpleNamespace(item_id="SQ:42", title=title)

    def play_uri(self, uri: str = "", meta: str = "", title: str = "", **_kw: Any) -> None:
        self.played_uris.append((uri, meta, title))
        self.transport_state = "PLAYING"

    def join(self, master: Any) -> None:
        self.joined_to = master

    def unjoin(self) -> None:
        self.unjoined = True


class FakeMusicService:
    def __init__(self, _name: str, token_store: EncryptedFileTokenStore, device: Any) -> None:
        self.token_store = token_store
        self.device = device
        self.service_id = "201"
        self.service_type = "51463"
        self.auth_type = "AppLink"
        self.desc = "SA_RINCON51463_"
        self.available_search_categories = ["all", "tracks", "albums", "playlists", "artists"]
        self.link_code = "LC-TEST"
        self.link_device_id = "DEV-TEST"
        self.raise_auth_exc: BaseException | None = None
        self.validate_empty = False
        self.validate_fail = False

    def sonos_uri_from_id(self, item_id: str) -> str:
        return f"soco://{item_id}?sid=201&sn=0"

    def begin_authentication(self) -> str:
        return "https://www.amazon.de/a/code"

    def complete_authentication(
        self, link_code: str | None = None, link_device_id: str | None = None
    ) -> None:
        assert link_code == "LC-TEST"
        assert link_device_id == "DEV-TEST"
        self.token_store.save_token_pair("201", self.device.household_id, ("TOK", "KEY"))

    def search(self, category: str, term: str, index: int = 0, count: int = 30) -> list[Any]:
        if self.raise_auth_exc:
            raise self.raise_auth_exc
        return [
            SimpleNamespace(
                id="catalog:playlist:asin:B01M8Q0IC9",
                item_type="playlist",
                title=f"Deutsche Weihnachtslieder ({term})",
                artist=None,
                album=None,
                album_art_uri={
                    "@requiresAuthentication": "false",
                    "#text": "https://m.media-amazon.com/pl.svg",
                },
                can_play=True,
                can_enumerate=True,
            )
        ]

    def get_metadata(self, item_id: str = "root", index: int = 0, count: int = 50) -> list[Any]:
        if self.raise_auth_exc:
            raise self.raise_auth_exc
        if self.validate_empty:
            return []
        if self.validate_fail:
            raise RuntimeError("boom")
        return [
            SimpleNamespace(
                id="library",
                item_type="container",
                title="Library",
                album_art_uri={
                    "@requiresAuthentication": "false",
                    "#text": "https://m.media-amazon.com/lib.svg",
                },
                can_play=False,
                can_enumerate=True,
            )
        ]

    def get_media_metadata(self, item_id: str) -> dict[str, Any]:
        if self.raise_auth_exc:
            raise self.raise_auth_exc
        if self.validate_empty:
            return {}
        return {"id": item_id, "title": "Test Track"}


def _write_test_wav(path: Path) -> None:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(8000)
        frames = b"".join(
            struct.pack("<h", int(1000 * math.sin(2 * math.pi * 440 * i / 8000)))
            for i in range(800)
        )
        wav.writeframes(frames)
    path.write_bytes(buf.getvalue())


@pytest.fixture
def env(tmp_path: Path):
    speaker = FakeSpeaker()
    music_dir = tmp_path / "music"
    music_dir.mkdir()
    _write_test_wav(music_dir / "demo_song.wav")

    apk_path = tmp_path / "sonos-music-controller.apk"
    apk_bytes = b"FAKE-APK-BINARY-PAYLOAD-123"
    apk_path.write_bytes(apk_bytes)

    settings = Settings(
        SONOS_API_TOKEN=TEST_TOKEN,
        SONOS_CONFIG_DIR=tmp_path / "cfg",
        SONOS_DB_PATH=tmp_path / "state.db",
        SONOS_LOCAL_MEDIA_DIR=music_dir,
        SONOS_DEFAULT_SPEAKER_IP=speaker.ip_address,
        SONOS_LAN_HOST="192.168.1.100",
        SONOS_APK_PATH=apk_path,
        SONOS_ENABLE_UPNP_EVENTS=False,
        SONOS_ENABLE_BACKGROUND_POLLING=False,
    )
    db = Database(settings.SONOS_DB_PATH)
    token_store = EncryptedFileTokenStore(config_dir=settings.SONOS_CONFIG_DIR)
    fake_ms = FakeMusicService("Amazon Music", token_store, speaker)

    sonos = SonosManager(
        settings,
        db,
        speaker_factory=lambda ip: speaker
        if ip == speaker.ip_address
        else FakeSpeaker(ip=ip, uid=f"RINCON_{ip.replace('.', '')}", name=f"Room {ip}"),
        discover_fn=lambda timeout=4: {speaker},
    )
    amazon = AmazonMusicService(
        settings,
        db,
        sonos,
        token_store=token_store,
        service_factory=lambda _n, _ts, _dev: fake_ms,
    )

    def _radio_client() -> httpx.AsyncClient:
        def handler(request: httpx.Request) -> httpx.Response:
            u = str(request.url)
            if "good.mp3" in u:
                return httpx.Response(200, headers={"content-type": "audio/mpeg"})
            if "html.example" in u:
                return httpx.Response(200, headers={"content-type": "text/html"})
            if "redir-bad" in u:
                return httpx.Response(
                    302, headers={"location": "http://127.0.0.1:8780/api/v1/health"}
                )
            return httpx.Response(404)

        return httpx.AsyncClient(transport=httpx.MockTransport(handler), follow_redirects=False)

    radio = RadioService(
        db,
        sonos,
        http_client_factory=_radio_client,
        url_resolver=lambda _h: ["93.184.216.34"],
    )
    local_media = LocalMediaService(settings, db, sonos)
    events = EventHub(settings, sonos)
    container = AppContainer(
        settings=settings,
        db=db,
        rate_limiter=SlidingWindowRateLimiter(max_requests=500, window_seconds=60.0),
        sonos=sonos,
        amazon=amazon,
        radio=radio,
        local_media=local_media,
        events=events,
    )
    app = create_app(settings=settings, container=container)
    with TestClient(app) as client:
        yield SimpleNamespace(
            client=client,
            speaker=speaker,
            fake_ms=fake_ms,
            token_store=token_store,
            settings=settings,
            apk_sha256=hashlib.sha256(apk_bytes).hexdigest(),
            container=container,
        )


def test_health_and_auth_enforcement(env: Any) -> None:
    c: TestClient = env.client
    r = c.get("/api/v1/health")
    assert r.status_code == 200
    body = r.json()
    assert body["status"] == "ok"
    assert body["soco_version"] == "0.33.2"
    assert body["amazon_authenticated"] is False

    # Missing or invalid token rejected with unified error envelope
    r_noauth = c.get("/api/v1/devices")
    assert r_noauth.status_code == 401
    assert r_noauth.json()["error"]["code"] == "UNAUTHORIZED"

    assert c.get("/api/v1/devices", headers={"X-API-Key": TEST_TOKEN}).status_code == 200
    assert c.get(f"/api/v1/devices?token={TEST_TOKEN}").status_code == 200
    assert c.get("/api/v1/devices", headers=AUTH_HEADERS).status_code == 200


def test_unset_api_token_fails_closed(tmp_path: Path) -> None:
    settings = Settings(
        SONOS_API_TOKEN="",
        SONOS_CONFIG_DIR=tmp_path / "cfg",
        SONOS_DB_PATH=tmp_path / "state.db",
        SONOS_ENABLE_UPNP_EVENTS=False,
        SONOS_ENABLE_BACKGROUND_POLLING=False,
    )
    app = create_app(settings=settings)
    with TestClient(app) as client:
        assert client.get("/api/v1/health").status_code == 200
        res = client.get("/api/v1/devices")
        assert res.status_code == 503
        assert res.json()["error"]["code"] == "UNAUTHORIZED"


def test_devices_sound_groups_and_playback(env: Any) -> None:
    c: TestClient = env.client
    sp: FakeSpeaker = env.speaker

    disc = c.post("/api/v1/devices/discover", headers=AUTH_HEADERS)
    assert disc.status_code == 200
    assert disc.json()["devices"][0]["id"] == "RINCON_TEST01"
    assert len(disc.json()["groups"]) == 1

    # Manual device CRUD + invalid IP rejection
    assert (
        c.post(
            "/api/v1/devices/manual", json={"ip_address": "not-an-ip"}, headers=AUTH_HEADERS
        ).status_code
        == 422
    )
    added = c.post(
        "/api/v1/devices/manual",
        json={"ip_address": "192.168.1.60", "room_name": "Küche"},
        headers=AUTH_HEADERS,
    )
    assert added.status_code == 200
    manual_id = added.json()["id"]
    assert c.delete(f"/api/v1/devices/manual/{manual_id}", headers=AUTH_HEADERS).status_code == 200

    # Status + proxied artwork URL
    st = c.get("/api/v1/devices/RINCON_TEST01/status", headers=AUTH_HEADERS)
    assert st.status_code == 200
    st_json = st.json()
    assert st_json["current_track"]["source"] == "AMAZON_MUSIC"
    assert st_json["current_track"]["album_art_url"].startswith("/api/v1/artwork?url=")
    assert st_json["current_track"]["duration_seconds"] == 149
    assert st_json["current_track"]["position_seconds"] == 30
    assert st_json["current_track"]["remaining_seconds"] == 119

    # Sound settings + balance conversion + SoCoUPnPException capability detection
    snd = c.put(
        "/api/v1/devices/RINCON_TEST01/sound",
        json={"bass": 5, "treble": -2, "loudness": False, "balance": 20},
        headers=AUTH_HEADERS,
    )
    assert snd.status_code == 200
    assert sp.balance == (80, 100)
    assert snd.json()["balance"] == 20
    sp.fail_treble = True
    snd2 = c.get("/api/v1/devices/RINCON_TEST01/sound", headers=AUTH_HEADERS)
    assert snd2.json()["supports_treble"] is False
    assert snd2.json()["supports_bass"] is True
    sp.fail_treble = False

    # Groups (re-add second speaker first)
    readded = c.post(
        "/api/v1/devices/manual",
        json={"ip_address": "192.168.1.60", "room_name": "Küche"},
        headers=AUTH_HEADERS,
    )
    assert readded.status_code == 200
    grp = c.post(
        "/api/v1/groups",
        json={"coordinator_id": "RINCON_TEST01", "member_ids": [readded.json()["id"]]},
        headers=AUTH_HEADERS,
    )
    assert grp.status_code == 200
    assert (
        c.put(
            "/api/v1/groups/RINCON_TEST01/volume", json={"volume": 40}, headers=AUTH_HEADERS
        ).status_code
        == 200
    )
    assert (
        c.put(
            "/api/v1/groups/RINCON_TEST01/mute", json={"mute": True}, headers=AUTH_HEADERS
        ).status_code
        == 200
    )
    assert (
        c.post(
            f"/api/v1/groups/RINCON_TEST01/members/{readded.json()['id']}/remove",
            headers=AUTH_HEADERS,
        ).status_code
        == 200
    )

    # Playback controls
    assert (
        c.post("/api/v1/devices/RINCON_TEST01/pause", headers=AUTH_HEADERS).json()[
            "transport_state"
        ]
        == "PAUSED_PLAYBACK"
    )
    assert (
        c.post("/api/v1/devices/RINCON_TEST01/play", headers=AUTH_HEADERS).json()["transport_state"]
        == "PLAYING"
    )
    assert (
        c.post("/api/v1/devices/RINCON_TEST01/stop", headers=AUTH_HEADERS).json()["transport_state"]
        == "STOPPED"
    )
    assert c.post("/api/v1/devices/RINCON_TEST01/next", headers=AUTH_HEADERS).status_code == 200
    assert c.post("/api/v1/devices/RINCON_TEST01/previous", headers=AUTH_HEADERS).status_code == 200
    assert (
        c.post(
            "/api/v1/devices/RINCON_TEST01/seek",
            json={"position_seconds": 45},
            headers=AUTH_HEADERS,
        ).status_code
        == 200
    )
    assert (
        c.put(
            "/api/v1/devices/RINCON_TEST01/volume", json={"volume": 30}, headers=AUTH_HEADERS
        ).json()["volume"]
        == 30
    )
    assert (
        c.put(
            "/api/v1/devices/RINCON_TEST01/volume", json={"delta": -5}, headers=AUTH_HEADERS
        ).json()["volume"]
        == 25
    )
    assert (
        c.put("/api/v1/devices/RINCON_TEST01/volume", json={}, headers=AUTH_HEADERS).status_code
        == 422
    )
    assert (
        c.put(
            "/api/v1/devices/RINCON_TEST01/mute", json={"mute": True}, headers=AUTH_HEADERS
        ).json()["mute"]
        is True
    )
    mode = c.put(
        "/api/v1/devices/RINCON_TEST01/mode",
        json={"shuffle": True, "repeat": "ONE", "crossfade": True},
        headers=AUTH_HEADERS,
    ).json()
    assert mode["shuffle"] is True and mode["repeat"] == "ONE" and mode["crossfade"] is True
    assert (
        c.put(
            "/api/v1/devices/RINCON_TEST01/sleep-timer", json={"seconds": 900}, headers=AUTH_HEADERS
        ).json()["sleep_timer_seconds"]
        == 900
    )


def test_queue_endpoints_and_save_fallback(env: Any) -> None:
    c: TestClient = env.client
    sp: FakeSpeaker = env.speaker

    q = c.get("/api/v1/devices/RINCON_TEST01/queue", headers=AUTH_HEADERS)
    assert q.status_code == 200
    assert q.json()["total"] == 2
    assert q.json()["items"][0]["is_current"] is True

    add = c.post(
        "/api/v1/devices/RINCON_TEST01/queue",
        json={"uri": "https://ex.com/a.mp3", "title": "Track A", "play_next": True},
        headers=AUTH_HEADERS,
    )
    assert add.status_code == 200 and add.json()["ok"] is True

    assert (
        c.post(
            "/api/v1/devices/RINCON_TEST01/queue/play", json={"index": 1}, headers=AUTH_HEADERS
        ).status_code
        == 200
    )
    assert 1 in sp.played_indices

    reorder = c.post(
        "/api/v1/devices/RINCON_TEST01/queue/reorder",
        json={"from_index": 0, "to_index": 1},
        headers=AUTH_HEADERS,
    )
    assert reorder.status_code == 200
    reorder_calls = [args for name, args in sp.avTransport.calls if name == "ReorderTracksInQueue"]
    assert reorder_calls[-1]["StartingIndex"] == 1
    assert reorder_calls[-1]["InsertBefore"] == 3

    saved_sonos = c.post(
        "/api/v1/devices/RINCON_TEST01/queue/save",
        json={"title": "Winter"},
        headers=AUTH_HEADERS,
    )
    assert saved_sonos.status_code == 200 and saved_sonos.json()["saved_as"] == "sonos_playlist"

    sp.fail_save_queue = True
    saved_local = c.post(
        "/api/v1/devices/RINCON_TEST01/queue/save",
        json={"title": "Fallback Mix"},
        headers=AUTH_HEADERS,
    )
    assert saved_local.status_code == 200 and saved_local.json()["saved_as"] == "local_playlist"

    assert (
        c.delete("/api/v1/devices/RINCON_TEST01/queue/0", headers=AUTH_HEADERS).status_code == 200
    )
    assert c.delete("/api/v1/devices/RINCON_TEST01/queue", headers=AUTH_HEADERS).status_code == 200


def test_amazon_auth_music_and_safe_queue_replace(env: Any) -> None:
    c: TestClient = env.client
    sp: FakeSpeaker = env.speaker
    ms: FakeMusicService = env.fake_ms

    assert (
        c.get("/api/v1/auth/amazon/status", headers=AUTH_HEADERS).json()["authenticated"] is False
    )
    beg = c.post("/api/v1/auth/amazon/begin", headers=AUTH_HEADERS)
    assert beg.status_code == 200 and beg.json()["link_code"] == "LC-TEST"
    assert c.get("/api/v1/auth/amazon/status", headers=AUTH_HEADERS).json()["pending"] is True
    comp = c.post("/api/v1/auth/amazon/complete", headers=AUTH_HEADERS)
    assert comp.status_code == 200 and comp.json()["authenticated"] is True

    svcs = c.get("/api/v1/music/services", headers=AUTH_HEADERS)
    assert svcs.status_code == 200
    assert "playlists" in svcs.json()["services"][0]["search_categories"]

    srch = c.get("/api/v1/music/search?q=Weihnachten&category=playlists", headers=AUTH_HEADERS)
    assert srch.status_code == 200
    item = srch.json()["items"][0]
    assert item["album_art_url"] == "/api/v1/artwork?url=https%3A%2F%2Fm.media-amazon.com%2Fpl.svg"

    brw = c.get("/api/v1/music/browse?item_id=root", headers=AUTH_HEADERS)
    assert brw.status_code == 200
    assert brw.json()["items"][0]["album_art_url"].startswith("/api/v1/artwork?url=")

    # Safe validation failure MUST NOT clear queue
    cleared_before = sp.queue_cleared
    ms.validate_empty = True
    bad_play = c.post(
        "/api/v1/music/play",
        json={
            "device_id": "RINCON_TEST01",
            "service": "amazon",
            "item_id": "catalog:playlist:asin:EMPTY",
            "item_type": "playlist",
            "title": "Empty Playlist",
            "action": "play_now",
        },
        headers=AUTH_HEADERS,
    )
    assert bad_play.status_code == 400
    assert sp.queue_cleared == cleared_before
    ms.validate_empty = False

    # Valid play clears queue and enqueues item
    ok_play = c.post(
        "/api/v1/music/play",
        json={
            "device_id": "RINCON_TEST01",
            "service": "amazon",
            "item_id": "catalog:playlist:asin:B01M8Q0IC9",
            "item_type": "playlist",
            "title": "Deutsche Weihnachtslieder",
            "action": "play_now",
            "shuffle": True,
        },
        headers=AUTH_HEADERS,
    )
    assert ok_play.status_code == 200 and ok_play.json()["ok"] is True
    assert sp.queue_cleared == cleared_before + 1

    # Both MusicServiceAuthException and requests.HTTPError(401) map to 401 AMAZON_AUTH_REQUIRED
    ms.raise_auth_exc = MusicServiceAuthException("expired")
    r1 = c.get("/api/v1/music/search?q=test", headers=AUTH_HEADERS)
    assert r1.status_code == 401 and r1.json()["error"]["code"] == "AMAZON_AUTH_REQUIRED"

    resp_401 = requests.Response()
    resp_401.status_code = 401
    ms.raise_auth_exc = requests.HTTPError("401 Unauthorized", response=resp_401)
    r2 = c.get("/api/v1/music/browse?item_id=root", headers=AUTH_HEADERS)
    assert r2.status_code == 401 and r2.json()["error"]["code"] == "AMAZON_AUTH_REQUIRED"
    ms.raise_auth_exc = None

    assert c.post("/api/v1/auth/amazon/logout", headers=AUTH_HEADERS).status_code == 200
    assert (
        c.get("/api/v1/auth/amazon/status", headers=AUTH_HEADERS).json()["authenticated"] is False
    )


def test_favorites_recent_and_radio(env: Any) -> None:
    c: TestClient = env.client

    favs = c.get("/api/v1/favorites", headers=AUTH_HEADERS).json()
    by_id = {f["id"]: f for f in favs["sonos_favorites"]}
    assert by_id["FV:2/4"]["kind"] == "stream" and by_id["FV:2/4"]["playable"] is True
    assert by_id["FV:2/3"]["kind"] == "container" and by_id["FV:2/3"]["playable"] is True
    assert by_id["FV:2/6"]["playable"] is False

    # Unplayable favorite rejected
    unplay = c.post(
        "/api/v1/favorites/play",
        json={"device_id": "RINCON_TEST01", "favorite_id": "FV:2/6", "source": "sonos"},
        headers=AUTH_HEADERS,
    )
    assert unplay.status_code == 400 and unplay.json()["error"]["code"] == "NOT_SUPPORTED"

    # Playable TuneIn favorite works and records recent play
    play_fav = c.post(
        "/api/v1/favorites/play",
        json={"device_id": "RINCON_TEST01", "favorite_id": "FV:2/4", "source": "sonos"},
        headers=AUTH_HEADERS,
    )
    assert play_fav.status_code == 200
    assert (
        c.get("/api/v1/recent?limit=5", headers=AUTH_HEADERS).json()["items"][0]["title"]
        == "Test Radio FM"
    )

    # Custom favorite CRUD
    cf = c.post(
        "/api/v1/favorites",
        json={
            "title": "My Tile",
            "kind": "stream",
            "uri": "https://stream.example.com/live.mp3",
            "is_quick_tile": True,
        },
        headers=AUTH_HEADERS,
    )
    assert cf.status_code == 200
    cf_id = cf.json()["id"]
    assert (
        c.put(
            f"/api/v1/favorites/{cf_id}", json={"title": "My Tile 2"}, headers=AUTH_HEADERS
        ).json()["title"]
        == "My Tile 2"
    )
    assert c.delete(f"/api/v1/favorites/{cf_id}", headers=AUTH_HEADERS).status_code == 200

    # Radio validate, SSRF redirect block, CRUD, TuneIn import, play
    assert (
        c.post(
            "/api/v1/radio/validate",
            json={"stream_url": "https://example.com/good.mp3"},
            headers=AUTH_HEADERS,
        ).json()["valid"]
        is True
    )
    assert (
        c.post(
            "/api/v1/radio/validate",
            json={"stream_url": "https://html.example/page"},
            headers=AUTH_HEADERS,
        ).json()["valid"]
        is False
    )
    bad_redir = c.post(
        "/api/v1/radio/validate",
        json={"stream_url": "https://example.com/redir-bad"},
        headers=AUTH_HEADERS,
    ).json()
    assert bad_redir["valid"] is False

    rad = c.post(
        "/api/v1/radio",
        json={
            "name": "Demo Radio",
            "stream_url": "https://example.com/good.mp3",
            "validate_stream": True,
        },
        headers=AUTH_HEADERS,
    )
    assert rad.status_code == 200
    rid = rad.json()["id"]
    assert c.get("/api/v1/radio", headers=AUTH_HEADERS).json()["stations"][0]["id"] == rid
    assert (
        c.put(f"/api/v1/radio/{rid}", json={"genre": "Pop"}, headers=AUTH_HEADERS).json()["genre"]
        == "Pop"
    )
    assert (
        c.post(
            "/api/v1/radio/play",
            json={"device_id": "RINCON_TEST01", "station_id": rid},
            headers=AUTH_HEADERS,
        ).status_code
        == 200
    )
    imp = c.post("/api/v1/radio/import-sonos", headers=AUTH_HEADERS).json()
    assert imp["imported"] == 1
    assert c.post("/api/v1/radio/import-sonos", headers=AUTH_HEADERS).json()["skipped"] == 1
    assert c.delete(f"/api/v1/radio/{rid}", headers=AUTH_HEADERS).status_code == 200


def test_local_media_hmac_range_and_apk_download(env: Any) -> None:
    c: TestClient = env.client

    scan = c.post("/api/v1/local-media/scan", headers=AUTH_HEADERS).json()
    assert scan["tracks"] == 1
    listing = c.get("/api/v1/local-media?q=demo", headers=AUTH_HEADERS).json()
    assert listing["total"] == 1
    track_id = listing["tracks"][0]["id"]

    # Play invokes speaker with signed URL
    played = c.post(
        "/api/v1/local-media/play",
        json={"device_id": "RINCON_TEST01", "track_id": track_id, "action": "play_now"},
        headers=AUTH_HEADERS,
    )
    assert played.status_code == 200
    assert "sig=" in env.speaker.played_uris[-1][0]

    # HMAC stream verification & Range support
    assert c.get(f"/api/v1/local-media/stream/{track_id}").status_code == 401
    exp, sig = sign_media_url(track_id, env.settings, ttl_seconds=60)
    full = c.get(f"/api/v1/local-media/stream/{track_id}?exp={exp}&sig={sig}")
    assert full.status_code == 200 and full.headers["accept-ranges"] == "bytes"
    part = c.get(
        f"/api/v1/local-media/stream/{track_id}?exp={exp}&sig={sig}",
        headers={"Range": "bytes=0-15"},
    )
    assert part.status_code == 206 and len(part.content) == 16
    assert part.headers["content-range"].startswith("bytes 0-15/")
    expired = c.get(f"/api/v1/local-media/stream/{track_id}?exp={int(time.time()) - 10}&sig={sig}")
    assert expired.status_code == 401

    # Cover absent -> 404
    assert c.get(f"/api/v1/local-media/cover/{track_id}", headers=AUTH_HEADERS).status_code == 404

    # APK download with SHA-256 header
    assert c.get("/downloads/sonos-music-controller.apk").status_code == 401
    apk_res = c.get("/downloads/sonos-music-controller.apk", headers=AUTH_HEADERS)
    assert apk_res.status_code == 200
    assert apk_res.headers["content-type"] == "application/vnd.android.package-archive"
    assert apk_res.headers["x-apk-sha256"] == env.apk_sha256


def test_artwork_proxy_ssrf_and_websocket(env: Any, monkeypatch: pytest.MonkeyPatch) -> None:
    c: TestClient = env.client

    # Block non-allowlisted host & metadata URL
    blocked = c.get(
        f"/api/v1/artwork?url={quote('https://evil.example.com/x.jpg', safe='')}",
        headers=AUTH_HEADERS,
    )
    assert blocked.status_code == 403
    meta_blocked = c.get(
        f"/api/v1/artwork?url={quote('http://169.254.169.254/latest/meta-data/', safe='')}",
        headers=AUTH_HEADERS,
    )
    assert meta_blocked.status_code == 403

    # Allow speaker /getaa URL with mocked httpx response
    def fake_transport(request: httpx.Request) -> httpx.Response:
        if "192.168.1.50:1400/getaa" in str(request.url):
            return httpx.Response(200, headers={"content-type": "image/jpeg"}, content=b"JPEGDATA")
        return httpx.Response(404)

    orig_async_client = httpx.AsyncClient
    monkeypatch.setattr(
        "app.routers.media_proxy.httpx.AsyncClient",
        lambda **kw: orig_async_client(
            transport=httpx.MockTransport(fake_transport), follow_redirects=False
        ),
    )
    encoded_art = quote("http://192.168.1.50:1400/getaa?s=1&u=abc", safe="")
    ok_art = c.get(f"/api/v1/artwork?url={encoded_art}&token={TEST_TOKEN}")
    assert ok_art.status_code == 200
    assert ok_art.content == b"JPEGDATA"
    assert ok_art.headers["content-type"] == "image/jpeg"

    # WebSocket rejects bad token, accepts valid token and replies to ping
    with pytest.raises(WebSocketDisconnect):
        with c.websocket_connect("/api/v1/events?token=wrong"):
            pass

    with c.websocket_connect(f"/api/v1/events?token={TEST_TOKEN}") as ws:
        ws.send_json({"type": "subscribe", "device_id": "RINCON_TEST01"})
        ws.send_json({"type": "ping"})
        pong = ws.receive_json()
        assert pong["type"] == "ping"
        assert isinstance(pong["ts"], int)
