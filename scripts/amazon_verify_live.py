"""Live Phase 1 verification for authenticated Amazon Music, Sonos favorites, radio, and balance."""

from __future__ import annotations

import json
import re
import sys
import time
from pathlib import Path
from typing import Any
from urllib.parse import quote as quote_url

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

from soco import SoCo  # noqa: E402
from soco.data_structures import (  # noqa: E402
    DidlMusicAlbum,
    DidlMusicTrack,
    DidlPlaylistContainer,
    DidlResource,
    to_didl_string,
)
from soco.music_services import MusicService  # noqa: E402

from app.services.token_store import EncryptedFileTokenStore  # noqa: E402

import os

SPEAKER_IP = os.environ.get("SONOS_DEFAULT_SPEAKER_IP", "192.168.1.50")
TEST_MP3_URL = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"


def _item_summary(item: Any) -> dict[str, Any]:
    tm = getattr(item, "track_metadata", None)
    art = getattr(item, "album_art_uri", None)
    if not art and tm is not None:
        art = getattr(tm, "album_art_uri", None)
    artist = getattr(item, "artist", None)
    if not artist and tm is not None:
        artist = getattr(tm, "artist", None)
    album = getattr(item, "album", None)
    if not album and tm is not None:
        album = getattr(tm, "album", None)
    duration = getattr(tm, "duration", None) if tm is not None else None
    return {
        "class": item.__class__.__name__,
        "id": getattr(item, "id", None),
        "item_id": getattr(item, "item_id", None),
        "item_type": getattr(item, "item_type", None),
        "title": getattr(item, "title", None),
        "artist": artist,
        "album": album,
        "album_art_uri": art,
        "duration": duration,
        "can_play": getattr(item, "can_play", None),
        "can_enumerate": getattr(item, "can_enumerate", None),
        "uri": getattr(item, "uri", None),
        "desc": getattr(item, "desc", None),
    }


def _detect_amazon_sn(s: SoCo) -> dict[str, Any]:
    out: dict[str, Any] = {"detected_sn": None, "sources": {}}
    # 1. Check current track URI
    try:
        uri = s.get_current_track_info().get("uri") or ""
        if "sid=201" in uri:
            m = re.search(r"[?&]sn=(\d+)", uri)
            if m:
                out["sources"]["current_track_uri"] = int(m.group(1))
                out["detected_sn"] = int(m.group(1))
    except Exception as exc:
        out["sources"]["current_track_error"] = str(exc)
    # 2. Check Sonos queue items
    try:
        q = s.get_queue(start=0, max_items=10)
        for qitem in q:
            for r in qitem.resources or []:
                if "sid=201" in (r.uri or ""):
                    m = re.search(r"[?&]sn=(\d+)", r.uri)
                    if m:
                        out["sources"]["queue_uri"] = int(m.group(1))
                        if out["detected_sn"] is None:
                            out["detected_sn"] = int(m.group(1))
                        break
            if "queue_uri" in out["sources"]:
                break
    except Exception as exc:
        out["sources"]["queue_error"] = str(exc)
    # 3. Check zone/favorites/playlists for sid=201
    try:
        for fav in s.music_library.get_sonos_favorites():
            for r in fav.resources or []:
                if "sid=201" in (r.uri or ""):
                    m = re.search(r"[?&]sn=(\d+)", r.uri)
                    if m:
                        out["sources"]["favorite_uri"] = int(m.group(1))
                        if out["detected_sn"] is None:
                            out["detected_sn"] = int(m.group(1))
    except Exception as exc:
        out["sources"]["favorites_error"] = str(exc)
    # 4. Probe systemProperties/deviceProperties safely
    for var in ("R_Svc201", "R_MusicServiceAccount"):
        try:
            res = s.systemProperties.GetString([("VariableName", var)])
            out["sources"][var] = res.get("StringValue")
        except Exception as exc:
            out["sources"][var] = f"ERR:{type(exc).__name__}"
    try:
        ms_list = s.musicServices.ListAvailableServices()
        out["sources"]["available_service_type_count"] = len(
            (ms_list.get("AvailableServiceTypeList") or "").split(",")
        )
    except Exception as exc:
        out["sources"]["music_services_error"] = str(exc)
    # 5. Check /status/accounts XML if exposed on S2
    try:
        import requests

        resp = requests.get(f"http://{s.ip_address}:1400/status/accounts", timeout=4)
        out["sources"]["status_accounts_http"] = resp.status_code
        if resp.status_code == 200:
            m = re.search(r'Type="51463"[^>]*SerialNum="(\d+)"', resp.text)
            if m:
                out["sources"]["status_accounts_sn"] = int(m.group(1))
                out["detected_sn"] = int(m.group(1))
    except Exception as exc:
        out["sources"]["status_accounts_error"] = str(exc)
    # 6. Check /music/accounts or GetSessionId not needed
    return out


def _wait_and_snapshot(s: SoCo, label: str, wait_sec: float = 3.0) -> dict[str, Any]:
    time.sleep(wait_sec)
    tinfo = s.get_current_transport_info()
    track = s.get_current_track_info()
    state = tinfo.get("current_transport_state")
    return {
        "strategy": label,
        "transport_state": state,
        "transport_status": tinfo.get("current_transport_status"),
        "track": {
            "title": track.get("title"),
            "artist": track.get("artist"),
            "album": track.get("album"),
            "album_art": track.get("album_art"),
            "duration": track.get("duration"),
            "position": track.get("position"),
            "playlist_position": track.get("playlist_position"),
            "uri": track.get("uri"),
        },
        "ok": state == "PLAYING",
    }


def _enqueue_raw(s: SoCo, uri: str, didl_meta: str) -> int:
    resp = s.avTransport.AddURIToQueue(
        [
            ("InstanceID", 0),
            ("EnqueuedURI", uri),
            ("EnqueuedURIMetaData", didl_meta),
            ("DesiredFirstTrackNumberEnqueued", 0),
            ("EnqueueAsNext", 0),
        ]
    )
    return int(resp["FirstTrackNumberEnqueued"])


def main() -> int:
    s = SoCo(SPEAKER_IP)
    store = EncryptedFileTokenStore()
    amz = MusicService("Amazon Music", token_store=store, device=s)

    report: dict[str, Any] = {
        "has_token_fresh_process": store.has_token(amz.service_id, s.household_id),
        "service_id": amz.service_id,
        "service_type": amz.service_type,
        "auth_type": amz.auth_type,
        "default_desc": amz.desc,
        "available_search_categories": amz.available_search_categories,
    }

    if not report["has_token_fresh_process"]:
        print(json.dumps({"ok": False, "error": "No saved Amazon token found"}))
        return 2

    # Detect sn
    sn_info = _detect_amazon_sn(s)
    report["sn_detection"] = sn_info
    sn = sn_info["detected_sn"] if sn_info["detected_sn"] is not None else 3
    token_desc = f"SA_RINCON{amz.service_type}_X_#Svc{amz.service_type}-0-Token"

    # Root browse & 1-level sub-browse
    try:
        root_items = list(amz.get_metadata("root", index=0, count=50))
        root_dump = []
        for item in root_items:
            summary = _item_summary(item)
            try:
                children = list(amz.get_metadata(item, index=0, count=10))
                summary["children_sample"] = [
                    {"title": getattr(c, "title", None), "id": getattr(c, "id", None), "class": c.__class__.__name__}
                    for c in children[:6]
                ]
                summary["children_count_returned"] = len(children)
            except Exception as exc:
                summary["children_error"] = f"{type(exc).__name__}: {exc}"
            root_dump.append(summary)
        report["root_browse"] = root_dump
    except Exception as exc:
        report["root_browse_error"] = f"{type(exc).__name__}: {exc}"

    # Search "Weihnachten"
    search_results: dict[str, Any] = {}
    first_playlist = None
    first_album = None
    first_track = None
    for cat in ("playlists", "tracks", "albums", "artists"):
        try:
            items = list(amz.search(cat, "Weihnachten", count=10))
            search_results[cat] = {
                "count": len(items),
                "sample": [_item_summary(i) for i in items[:5]],
            }
            if cat == "playlists" and items:
                first_playlist = items[0]
            elif cat == "albums" and items:
                first_album = items[0]
            elif cat == "tracks" and items:
                first_track = items[0]
        except Exception as exc:
            search_results[cat] = {"error": f"{type(exc).__name__}: {exc}"}
    report["search_weihnachten"] = search_results

    # Inspect metadata calls
    playlist_tracks: list[Any] = []
    if first_playlist is not None:
        try:
            playlist_tracks = list(amz.get_metadata(first_playlist, index=0, count=10))
            report["first_playlist_tracks"] = {
                "playlist_title": first_playlist.title,
                "playlist_id": first_playlist.id,
                "count": len(playlist_tracks),
                "sample": [_item_summary(t) for t in playlist_tracks[:3]],
            }
        except Exception as exc:
            report["first_playlist_tracks_error"] = f"{type(exc).__name__}: {exc}"

    album_tracks: list[Any] = []
    if first_album is not None:
        try:
            album_tracks = list(amz.get_metadata(first_album, index=0, count=10))
            report["first_album_tracks"] = {
                "album_title": first_album.title,
                "album_id": first_album.id,
                "count": len(album_tracks),
                "sample": [_item_summary(t) for t in album_tracks[:3]],
            }
        except Exception as exc:
            report["first_album_tracks_error"] = f"{type(exc).__name__}: {exc}"

    if first_track is not None:
        try:
            report["first_track_media_metadata"] = amz.get_media_metadata(first_track.id)
        except Exception as exc:
            report["first_track_media_metadata_error"] = f"{type(exc).__name__}: {exc}"
        try:
            uri_res = amz.get_media_uri(first_track.id)
            # Only show scheme/host/extension, never signed query params
            report["first_track_media_uri_probe"] = {
                "ok": bool(uri_res),
                "scheme": uri_res.split("://", 1)[0] if uri_res and "://" in uri_res else str(uri_res)[:40],
                "length": len(uri_res) if uri_res else 0,
            }
        except Exception as exc:
            report["first_track_media_uri_probe"] = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}

    # Live Playback Verification
    initial_vol = s.volume
    initial_balance = s.balance
    initial_transport = s.get_current_transport_info()
    report["initial_state"] = {
        "volume": initial_vol,
        "balance": list(initial_balance),
        "transport_state": initial_transport.get("current_transport_state"),
    }

    playlist_attempts: list[dict[str, Any]] = []
    winning_playlist_strategy = None
    winning_track_strategy = None

    try:
        s.volume = 12

        if first_playlist is not None:
            quoted_pl = quote_url(first_playlist.id.encode("utf-8"), safe="")

            # Strategy A: Direct SoCo add_to_queue(playlist)
            try:
                s.clear_queue()
                pos = s.add_to_queue(first_playlist)
                s.play_from_queue(pos - 1)
                snap = _wait_and_snapshot(s, "A_direct_add_to_queue")
                playlist_attempts.append(snap)
                if snap["ok"]:
                    winning_playlist_strategy = snap["strategy"]
            except Exception as exc:
                playlist_attempts.append({"strategy": "A_direct_add_to_queue", "ok": False, "error": f"{type(exc).__name__}: {exc}"})

            # Strategy B1: DidlPlaylistContainer + token_desc + playlist.resources[0].uri
            if not winning_playlist_strategy:
                try:
                    s.clear_queue()
                    uri = first_playlist.resources[0].uri
                    container = DidlPlaylistContainer(
                        title=first_playlist.title,
                        parent_id="0",
                        item_id=first_playlist.item_id,
                        desc=token_desc,
                        resources=[DidlResource(uri=uri, protocol_info="x-rincon-cpcontainer:*:*:*")],
                    )
                    pos = _enqueue_raw(s, uri, to_didl_string(container))
                    s.play_from_queue(pos - 1)
                    snap = _wait_and_snapshot(s, "B1_container_default_uri_token_desc")
                    playlist_attempts.append(snap)
                    if snap["ok"]:
                        winning_playlist_strategy = snap["strategy"]
                except Exception as exc:
                    playlist_attempts.append({"strategy": "B1_container_default_uri_token_desc", "ok": False, "error": f"{type(exc).__name__}: {exc}"})

            # Strategy B2: DidlPlaylistContainer + token_desc + x-rincon-cpcontainer:1006206c{id}?sid=201&flags=8300&sn={sn}
            for test_sn in (sn, 0):
                if winning_playlist_strategy:
                    break
                label = f"B2_container_1006206c_sn{test_sn}"
                try:
                    s.clear_queue()
                    didl_id = f"1006206c{quoted_pl}"
                    uri = f"x-rincon-cpcontainer:{didl_id}?sid=201&flags=8300&sn={test_sn}"
                    container = DidlPlaylistContainer(
                        title=first_playlist.title,
                        parent_id="0",
                        item_id=didl_id,
                        desc=token_desc,
                        resources=[DidlResource(uri=uri, protocol_info="x-rincon-cpcontainer:*:*:*")],
                    )
                    pos = _enqueue_raw(s, uri, to_didl_string(container))
                    s.play_from_queue(pos - 1)
                    snap = _wait_and_snapshot(s, label)
                    playlist_attempts.append(snap)
                    if snap["ok"]:
                        winning_playlist_strategy = label
                except Exception as exc:
                    playlist_attempts.append({"strategy": label, "ok": False, "error": f"{type(exc).__name__}: {exc}"})

            # Strategy C1: Expand playlist tracks -> default SoCo add_to_queue
            if not winning_playlist_strategy and playlist_tracks:
                try:
                    s.clear_queue()
                    for tr in playlist_tracks[:5]:
                        s.add_to_queue(tr)
                    s.play_from_queue(0)
                    snap = _wait_and_snapshot(s, "C1_expand_tracks_default")
                    playlist_attempts.append(snap)
                    if snap["ok"]:
                        winning_playlist_strategy = snap["strategy"]
                        winning_track_strategy = "default_soco_track"
                except Exception as exc:
                    playlist_attempts.append({"strategy": "C1_expand_tracks_default", "ok": False, "error": f"{type(exc).__name__}: {exc}"})

            # Strategy C2: Expand playlist tracks -> soco://...?sid=201&sn={sn} + token_desc
            if not winning_playlist_strategy and playlist_tracks:
                for test_sn in (sn, 0):
                    if winning_playlist_strategy:
                        break
                    label = f"C2_expand_tracks_soco_sn{test_sn}_token_desc"
                    try:
                        s.clear_queue()
                        for tr in playlist_tracks[:5]:
                            q_id = quote_url(tr.id.encode("utf-8"), safe="")
                            uri = f"soco://{q_id}?sid=201&sn={test_sn}"
                            didl_tr = DidlMusicTrack(
                                title=tr.title,
                                parent_id="0",
                                item_id=tr.item_id,
                                desc=token_desc,
                                resources=[DidlResource(uri=uri, protocol_info="DUMMY")],
                            )
                            _enqueue_raw(s, uri, to_didl_string(didl_tr))
                        s.play_from_queue(0)
                        snap = _wait_and_snapshot(s, label)
                        playlist_attempts.append(snap)
                        if snap["ok"]:
                            winning_playlist_strategy = label
                            winning_track_strategy = f"soco_sn{test_sn}_token_desc"
                    except Exception as exc:
                        playlist_attempts.append({"strategy": label, "ok": False, "error": f"{type(exc).__name__}: {exc}"})

            # Strategy C3: Expand playlist tracks -> x-sonosapi-hls-static:{quoted_id}?sid=201&flags=40&sn={sn} + DidlMusicTrack
            if not winning_playlist_strategy and playlist_tracks:
                for test_sn in (sn, 0):
                    if winning_playlist_strategy:
                        break
                    label = f"C3_expand_tracks_hls_static_sn{test_sn}"
                    try:
                        s.clear_queue()
                        for tr in playlist_tracks[:5]:
                            q_id = quote_url(tr.id.encode("utf-8"), safe="")
                            uri = f"x-sonosapi-hls-static:{q_id}?sid=201&flags=40&sn={test_sn}"
                            didl_tr = DidlMusicTrack(
                                title=tr.title,
                                parent_id="0",
                                item_id=f"00032020{q_id}",
                                desc=token_desc,
                                resources=[DidlResource(uri=uri, protocol_info="sonos.com-http:*:application/x-mpegURL:*")],
                            )
                            _enqueue_raw(s, uri, to_didl_string(didl_tr))
                        s.play_from_queue(0)
                        snap = _wait_and_snapshot(s, label)
                        playlist_attempts.append(snap)
                        if snap["ok"]:
                            winning_playlist_strategy = label
                            winning_track_strategy = f"hls_static_sn{test_sn}"
                    except Exception as exc:
                        playlist_attempts.append({"strategy": label, "ok": False, "error": f"{type(exc).__name__}: {exc}"})

        report["playlist_playback"] = {
            "winning_strategy": winning_playlist_strategy,
            "attempts": playlist_attempts,
        }

        # Test pause / resume / next on playing Amazon playlist
        if winning_playlist_strategy:
            ctrl: dict[str, Any] = {}
            before_track = s.get_current_track_info().get("title")
            s.pause()
            time.sleep(1.0)
            ctrl["after_pause_state"] = s.get_current_transport_info().get("current_transport_state")
            s.play()
            time.sleep(1.5)
            ctrl["after_resume_state"] = s.get_current_transport_info().get("current_transport_state")
            try:
                s.next()
                time.sleep(2.5)
                after_info = s.get_current_track_info()
                ctrl["after_next_state"] = s.get_current_transport_info().get("current_transport_state")
                ctrl["before_next_title"] = before_track
                ctrl["after_next_title"] = after_info.get("title")
                ctrl["next_advanced"] = after_info.get("title") != before_track
            except Exception as exc:
                ctrl["next_error"] = f"{type(exc).__name__}: {exc}"
            report["amazon_transport_controls"] = ctrl

        # Helper to enqueue a single track using best known strategy
        def _play_single_track(tr: Any, label: str) -> dict[str, Any]:
            q_id = quote_url(tr.id.encode("utf-8"), safe="")
            for mode in ("default", f"soco_sn{sn}", f"hls_static_sn{sn}"):
                try:
                    s.clear_queue()
                    if mode == "default":
                        s.add_to_queue(tr)
                    elif mode.startswith("soco_"):
                        uri = f"soco://{q_id}?sid=201&sn={sn}"
                        d = DidlMusicTrack(
                            title=tr.title,
                            parent_id="0",
                            item_id=tr.item_id,
                            desc=token_desc,
                            resources=[DidlResource(uri=uri, protocol_info="DUMMY")],
                        )
                        _enqueue_raw(s, uri, to_didl_string(d))
                    else:
                        uri = f"x-sonosapi-hls-static:{q_id}?sid=201&flags=40&sn={sn}"
                        d = DidlMusicTrack(
                            title=tr.title,
                            parent_id="0",
                            item_id=f"00032020{q_id}",
                            desc=token_desc,
                            resources=[DidlResource(uri=uri, protocol_info="sonos.com-http:*:application/x-mpegURL:*")],
                        )
                        _enqueue_raw(s, uri, to_didl_string(d))
                    s.play_from_queue(0)
                    snap = _wait_and_snapshot(s, f"{label}:{mode}")
                    if snap["ok"]:
                        return snap
                except Exception as exc:
                    if mode == f"hls_static_sn{sn}":
                        return {"strategy": f"{label}:{mode}", "ok": False, "error": f"{type(exc).__name__}: {exc}"}
            return {"strategy": label, "ok": False}

        # Single Amazon track test
        if first_track is not None:
            report["single_track_playback"] = _play_single_track(first_track, "single_track")

        # Amazon album test (direct container or expanded tracks)
        if first_album is not None:
            alb_attempts = []
            alb_ok = False
            try:
                s.clear_queue()
                pos = s.add_to_queue(first_album)
                s.play_from_queue(pos - 1)
                snap = _wait_and_snapshot(s, "album_direct_add_to_queue")
                alb_attempts.append(snap)
                alb_ok = snap["ok"]
            except Exception as exc:
                alb_attempts.append({"strategy": "album_direct_add_to_queue", "ok": False, "error": f"{type(exc).__name__}: {exc}"})
            if not alb_ok:
                try:
                    q_alb = quote_url(first_album.id.encode("utf-8"), safe="")
                    didl_id = f"1004206c{q_alb}"
                    uri = f"x-rincon-cpcontainer:{didl_id}?sid=201&flags=8300&sn={sn}"
                    d = DidlMusicAlbum(
                        title=first_album.title,
                        parent_id="0",
                        item_id=didl_id,
                        desc=token_desc,
                        resources=[DidlResource(uri=uri, protocol_info="x-rincon-cpcontainer:*:*:*")],
                    )
                    s.clear_queue()
                    pos = _enqueue_raw(s, uri, to_didl_string(d))
                    s.play_from_queue(pos - 1)
                    snap = _wait_and_snapshot(s, f"album_1004206c_sn{sn}")
                    alb_attempts.append(snap)
                    alb_ok = snap["ok"]
                except Exception as exc:
                    alb_attempts.append({"strategy": f"album_1004206c_sn{sn}", "ok": False, "error": f"{type(exc).__name__}: {exc}"})
            if not alb_ok and album_tracks:
                snap = _play_single_track(album_tracks[0], "album_expanded_first_track")
                alb_attempts.append(snap)
                alb_ok = snap["ok"]
            report["album_playback"] = {"ok": alb_ok, "attempts": alb_attempts}

        # TuneIn Sonos favorite test
        try:
            favs = list(s.music_library.get_sonos_favorites())
            tunein_fav = next(
                (f for f in favs if f.resources and "tunein" in (f.resources[0].uri or "").lower()),
                None,
            )
            if tunein_fav is not None:
                s.play_uri(tunein_fav.resources[0].uri, meta=getattr(tunein_fav, "resource_meta_data", "") or "")
                report["tunein_favorite_playback"] = _wait_and_snapshot(s, f"tunein:{tunein_fav.title}")
            else:
                report["tunein_favorite_playback"] = {"ok": False, "error": "No TuneIn favorite found"}
        except Exception as exc:
            report["tunein_favorite_playback"] = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}

        # Direct MP3 stream test
        try:
            s.play_uri(TEST_MP3_URL, title="Phase 1 Direct MP3 Test")
            mp3_snap = _wait_and_snapshot(s, "direct_mp3")
            s.stop()
            time.sleep(1.0)
            mp3_snap["after_stop_state"] = s.get_current_transport_info().get("current_transport_state")
            report["direct_mp3_playback"] = mp3_snap
        except Exception as exc:
            report["direct_mp3_playback"] = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}

        # Balance setter check (restore immediately)
        try:
            s.balance = (90, 100)
            after_set = list(s.balance)
            s.balance = tuple(initial_balance)
            after_restore = list(s.balance)
            report["balance_setter_test"] = {
                "ok": True,
                "initial": list(initial_balance),
                "after_set_90_100": after_set,
                "after_restore": after_restore,
                "effective": after_set == [90, 100],
            }
        except Exception as exc:
            report["balance_setter_test"] = {"ok": False, "error": f"{type(exc).__name__}: {exc}"}

    finally:
        try:
            s.stop()
        except Exception:
            pass
        try:
            s.volume = int(initial_vol)
        except Exception:
            pass
        try:
            s.balance = tuple(initial_balance)
        except Exception:
            pass

    print(json.dumps(report, indent=2, ensure_ascii=False, default=str))
    return 0 if winning_playlist_strategy else 1


if __name__ == "__main__":
    raise SystemExit(main())
