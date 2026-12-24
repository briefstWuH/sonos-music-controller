"""Live end-to-end verification against the running systemd FastAPI backend and Sonos speaker."""

from __future__ import annotations

import asyncio
import hashlib
import json
import time
from pathlib import Path

import httpx
import websockets

CONFIG_ENV = Path.home() / ".config" / "sonos-music-controller" / "config.env"
BASE_URL = "http://127.0.0.1:8780"
WS_URL = "ws://127.0.0.1:8780/api/v1/events"
REPO_ROOT = Path(__file__).resolve().parent.parent
APK_PATH = REPO_ROOT / "deployment" / "artifacts" / "sonos-music-controller.apk"


def _load_env_map() -> dict[str, str]:
    values: dict[str, str] = {}
    for line in CONFIG_ENV.read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.strip().startswith("#"):
            key, val = line.split("=", 1)
            values[key.strip()] = val.strip()
    return values


async def _ws_probe(token: str) -> dict:
    async with websockets.connect(f"{WS_URL}?token={token}", open_timeout=8) as ws:
        await ws.send(json.dumps({"type": "ping"}))
        seen = []
        deadline = time.monotonic() + 8.0
        while time.monotonic() < deadline and len(seen) < 3:
            raw = await asyncio.wait_for(ws.recv(), timeout=5.0)
            msg = json.loads(raw)
            seen.append(msg.get("type"))
            if msg.get("type") == "status_update":
                return {"ok": True, "event_types": seen, "device_id": msg.get("device_id")}
        return {"ok": bool(seen), "event_types": seen}


def _wait_for_state(
    client: httpx.Client,
    device_id: str,
    headers: dict[str, str],
    expected: str,
    timeout: float = 12.0,
) -> dict:
    deadline = time.monotonic() + timeout
    last: dict = {}
    while time.monotonic() < deadline:
        last = client.get(f"/api/v1/devices/{device_id}/status", headers=headers).json()
        if last.get("transport_state") == expected:
            return last
        time.sleep(0.8)
    return last


def main() -> int:
    env_map = _load_env_map()
    token = env_map.get("SONOS_API_TOKEN", "")
    if not token:
        raise RuntimeError("SONOS_API_TOKEN missing in config.env")
    target_ip = env_map.get("SONOS_DEFAULT_SPEAKER_IP", "")
    headers = {"Authorization": f"Bearer {token}"}
    results: dict = {}
    initial_vol = None

    with httpx.Client(base_url=BASE_URL, timeout=20.0) as client:
        # 1. Health (public)
        r = client.get("/api/v1/health")
        assert r.status_code == 200, f"health failed: {r.status_code} {r.text}"
        results["health"] = r.json()

        # 2. Auth enforcement
        r_unauth = client.get("/api/v1/devices")
        assert r_unauth.status_code == 401, f"expected 401 got {r_unauth.status_code}"
        results["auth_401_enforced"] = True

        # 3. Devices
        r = client.get("/api/v1/devices", headers=headers)
        assert r.status_code == 200, r.text
        devices = r.json()["devices"]
        speaker = next(
            (d for d in devices if d["ip_address"] == target_ip and d["online"]),
            next((d for d in devices if d["online"]), None),
        )
        assert speaker is not None, f"No online Sonos speaker found: {devices}"
        device_id = speaker["id"]
        initial_vol = speaker["volume"]
        results["device"] = {
            "id": device_id,
            "name": speaker["name"],
            "ip": speaker["ip_address"],
            "model": speaker["model_name"],
            "initial_volume": initial_vol,
        }

        # 4. Amazon status (reuses persisted Phase 1 token)
        r = client.get("/api/v1/auth/amazon/status", headers=headers)
        assert r.status_code == 200, r.text
        amz_status = r.json()
        assert amz_status["authenticated"] is True, f"Amazon not authenticated: {amz_status}"
        results["amazon_status"] = {
            "authenticated": True,
            "service_id": amz_status["service_id"],
        }

        # 5. Amazon search playlists
        r = client.get(
            "/api/v1/music/search",
            params={"q": "Weihnachten", "category": "playlists", "count": 20},
            headers=headers,
        )
        assert r.status_code == 200, r.text
        search_data = r.json()
        assert search_data["total_returned"] > 0
        first_pl = search_data["items"][0]
        results["amazon_search_playlists"] = {
            "count": search_data["total_returned"],
            "first_title": first_pl["title"],
            "first_id": first_pl["id"],
        }

        # 6. Amazon root browse
        r = client.get("/api/v1/music/browse", params={"item_id": "root"}, headers=headers)
        assert r.status_code == 200, r.text
        results["amazon_browse_root"] = [i["title"] for i in r.json()["items"]]

        try:
            client.put(
                f"/api/v1/devices/{device_id}/volume",
                json={"volume": 12},
                headers=headers,
            ).raise_for_status()

            # 7. Play Amazon playlist by stable ID + pause/resume/stop
            r = client.post(
                "/api/v1/music/play",
                json={
                    "device_id": device_id,
                    "service": "amazon",
                    "item_id": first_pl["id"],
                    "item_type": first_pl["item_type"],
                    "title": first_pl["title"],
                    "action": "play_now",
                    "shuffle": False,
                },
                headers=headers,
            )
            assert r.status_code == 200, r.text
            st = _wait_for_state(client, device_id, headers, "PLAYING", timeout=12.0)
            state_val = st.get("transport_state")
            assert state_val == "PLAYING", f"Expected PLAYING got {state_val}"
            track = st.get("current_track") or {}
            results["amazon_playlist_play"] = {
                "state": state_val,
                "title": track.get("title"),
                "artist": track.get("artist"),
                "source": track.get("source"),
            }

            r_pause = client.post(f"/api/v1/devices/{device_id}/pause", headers=headers)
            assert r_pause.status_code == 200
            st_pause = _wait_for_state(client, device_id, headers, "PAUSED_PLAYBACK", timeout=8.0)
            assert st_pause["transport_state"] == "PAUSED_PLAYBACK", st_pause["transport_state"]

            r_play = client.post(f"/api/v1/devices/{device_id}/play", headers=headers)
            assert r_play.status_code == 200
            st_play = _wait_for_state(client, device_id, headers, "PLAYING", timeout=8.0)
            assert st_play["transport_state"] == "PLAYING", st_play["transport_state"]

            r_stop = client.post(f"/api/v1/devices/{device_id}/stop", headers=headers)
            assert r_stop.status_code == 200
            st_stop = _wait_for_state(client, device_id, headers, "STOPPED", timeout=8.0)
            assert st_stop["transport_state"] == "STOPPED", st_stop["transport_state"]
            results["transport_controls"] = {
                "pause": "PAUSED_PLAYBACK",
                "resume": "PLAYING",
                "stop": "STOPPED",
            }

            # 8. Favorites
            r = client.get("/api/v1/favorites", headers=headers)
            assert r.status_code == 200, r.text
            sonos_favs = r.json()["sonos_favorites"]
            unplayable_count = sum(1 for f in sonos_favs if not f["playable"])
            stream_fav = next(
                (f for f in sonos_favs if f["playable"] and f.get("kind") == "stream"),
                None,
            )
            assert stream_fav is not None, f"No playable stream favorite: {sonos_favs}"
            r = client.post(
                "/api/v1/favorites/play",
                json={"device_id": device_id, "favorite_id": stream_fav["id"], "source": "sonos"},
                headers=headers,
            )
            assert r.status_code == 200, r.text
            st_fav = _wait_for_state(client, device_id, headers, "PLAYING", timeout=15.0)
            assert st_fav["transport_state"] == "PLAYING", st_fav["transport_state"]
            results["sonos_favorites"] = {
                "count": len(sonos_favs),
                "unplayable_count": unplayable_count,
                "stream_played": stream_fav["title"],
                "state": st_fav["transport_state"],
            }

            # 9. Radio direct MP3 + invalid URL check
            r_bad = client.post(
                "/api/v1/radio/validate",
                json={"stream_url": "file:///etc/passwd"},
                headers=headers,
            )
            assert r_bad.status_code == 200 and r_bad.json()["valid"] is False
            r_mp3 = client.post(
                "/api/v1/radio/play",
                json={
                    "device_id": device_id,
                    "stream_url": "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
                    "name": "E2E Test MP3",
                },
                headers=headers,
            )
            assert r_mp3.status_code == 200, r_mp3.text
            st_mp3 = _wait_for_state(client, device_id, headers, "PLAYING", timeout=12.0)
            assert st_mp3["transport_state"] == "PLAYING", st_mp3["transport_state"]
            results["radio_mp3"] = {
                "state": st_mp3["transport_state"],
                "invalid_scheme_rejected": True,
            }

            # 10. Sound settings read
            r_snd = client.get(f"/api/v1/devices/{device_id}/sound", headers=headers)
            assert r_snd.status_code == 200, r_snd.text
            results["sound"] = r_snd.json()

        finally:
            try:
                client.post(f"/api/v1/devices/{device_id}/stop", headers=headers)
            except Exception:
                pass
            if initial_vol is not None:
                try:
                    client.put(
                        f"/api/v1/devices/{device_id}/volume",
                        json={"volume": initial_vol},
                        headers=headers,
                    )
                except Exception:
                    pass

        # 11. WebSocket live events
        results["websocket"] = asyncio.run(_ws_probe(token))

        # 12. APK download security (if APK exists)
        if APK_PATH.exists():
            r_dl_unauth = client.get("/downloads/sonos-music-controller.apk")
            assert r_dl_unauth.status_code == 401
            r_dl = client.get("/downloads/sonos-music-controller.apk", headers=headers)
            assert r_dl.status_code == 200
            expected_sha = hashlib.sha256(APK_PATH.read_bytes()).hexdigest()
            actual_sha = hashlib.sha256(r_dl.content).hexdigest()
            assert expected_sha == actual_sha
            results["apk_download"] = {
                "ok": True,
                "unauth_401": True,
                "content_type": r_dl.headers.get("content-type"),
                "bytes": len(r_dl.content),
                "sha256": actual_sha,
            }
        else:
            results["apk_download"] = {"skipped": "APK not built yet"}

    print(json.dumps(results, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
