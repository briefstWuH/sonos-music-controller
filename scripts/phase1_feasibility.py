"""Phase 1 hardware feasibility and Amazon Music AppLink verification script."""

from __future__ import annotations

import argparse
import json
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

import soco  # noqa: E402
from soco import SoCo, events  # noqa: E402
from soco.data_structures import DidlMusicAlbum, DidlPlaylistContainer, to_didl_string  # noqa: E402
from soco.exceptions import MusicServiceAuthException, SoCoException, SoCoUPnPException  # noqa: E402
from soco.music_services import MusicService  # noqa: E402

from app.services.token_store import (  # noqa: E402
    DEFAULT_CONFIG_DIR,
    EncryptedFileTokenStore,
    clear_pending_auth,
    load_pending_auth,
    save_pending_auth,
)

DEFAULT_SPEAKER_IP = "192.168.1.50"
TEST_MP3_URL = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"


def _safe_call(label: str, fn: Any) -> dict[str, Any]:
    try:
        return {"ok": True, "value": fn()}
    except (SoCoUPnPException, SoCoException, AttributeError, ValueError, RuntimeError) as exc:
        return {"ok": False, "error_type": type(exc).__name__, "error": str(exc)}


def _parse_didl_summary(meta_xml: str) -> dict[str, Any]:
    if not meta_xml:
        return {}
    try:
        root = ET.fromstring(meta_xml)
    except ET.ParseError as exc:
        return {"parse_error": str(exc)}
    item = None
    for tag in ("{urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/}item", "{urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/}container"):
        found = root.find(tag)
        if found is not None:
            item = found
            break
    if item is None:
        return {}
    out: dict[str, Any] = {"tag": item.tag.split("}")[-1]}
    for child in item:
        name = child.tag.split("}")[-1]
        if name in ("class", "title", "desc", "albumArtURI", "res"):
            if name == "res":
                out["protocol_info"] = child.attrib.get("protocolInfo")
            else:
                out[name] = child.text
    return out


def cmd_probe(speaker_ip: str, skip_playback: bool) -> int:
    report: dict[str, Any] = {
        "soco_version": soco.__version__,
        "target_ip": speaker_ip,
    }

    # 1. SSDP discovery
    discovered = []
    try:
        zones = soco.discover(timeout=5) or set()
        for z in sorted(zones, key=lambda x: x.ip_address):
            discovered.append({"ip": z.ip_address, "name": z.player_name, "uid": z.uid})
    except Exception as exc:
        report["ssdp_error"] = f"{type(exc).__name__}: {exc}"
    report["ssdp_discovered"] = discovered

    # 2. Direct speaker connection & capabilities
    s = SoCo(speaker_ip)
    speaker_info = _safe_call("speaker_info", s.get_speaker_info)
    report["identity"] = {
        "player_name": _safe_call("player_name", lambda: s.player_name),
        "uid": _safe_call("uid", lambda: s.uid),
        "ip_address": s.ip_address,
        "household_id": _safe_call("household_id", lambda: s.household_id),
        "is_coordinator": _safe_call("is_coordinator", lambda: s.is_coordinator),
        "group_members": _safe_call(
            "group_members",
            lambda: [{"ip": m.ip_address, "name": m.player_name, "uid": m.uid} for m in s.group.members],
        ),
        "speaker_info": speaker_info,
    }
    report["capabilities"] = {
        "volume": _safe_call("volume", lambda: s.volume),
        "mute": _safe_call("mute", lambda: s.mute),
        "bass": _safe_call("bass", lambda: s.bass),
        "treble": _safe_call("treble", lambda: s.treble),
        "loudness": _safe_call("loudness", lambda: s.loudness),
        "balance": _safe_call("balance", lambda: s.balance),
        "cross_fade": _safe_call("cross_fade", lambda: s.cross_fade),
        "play_mode": _safe_call("play_mode", lambda: s.play_mode),
        "sleep_timer": _safe_call("sleep_timer", s.get_sleep_timer),
        "transport_info": _safe_call("transport_info", s.get_current_transport_info),
        "track_info": _safe_call("track_info", s.get_current_track_info),
    }

    # 3. Safe direct MP3 playback test
    initial_transport = report["capabilities"]["transport_info"]
    initial_state = (
        initial_transport["value"].get("current_transport_state")
        if initial_transport.get("ok")
        else None
    )
    initial_vol = report["capabilities"]["volume"].get("value")
    if skip_playback:
        report["playback_test"] = {"skipped": True, "reason": "--skip-playback"}
    elif initial_state == "PLAYING":
        report["playback_test"] = {
            "skipped": True,
            "reason": "Speaker is currently PLAYING; avoiding disruption",
            "initial_state": initial_state,
        }
    else:
        pb: dict[str, Any] = {"initial_state": initial_state, "initial_volume": initial_vol}
        try:
            s.volume = 10
            s.play_uri(TEST_MP3_URL, title="Phase 1 Feasibility Test MP3")
            time.sleep(2.5)
            pb["after_play_transport"] = s.get_current_transport_info()
            pb["after_play_track"] = s.get_current_track_info()
            s.pause()
            time.sleep(1.0)
            pb["after_pause_transport"] = s.get_current_transport_info()
            s.play()
            time.sleep(1.0)
            pb["after_resume_transport"] = s.get_current_transport_info()
            s.stop()
            time.sleep(1.0)
            pb["after_stop_transport"] = s.get_current_transport_info()
            pb["ok"] = True
        except Exception as exc:
            pb["ok"] = False
            pb["error"] = f"{type(exc).__name__}: {exc}"
        finally:
            if initial_vol is not None:
                try:
                    s.volume = int(initial_vol)
                except Exception:
                    pass
        report["playback_test"] = pb

    # 4. Sonos favorites
    fav_report: list[dict[str, Any]] = []
    try:
        favs = s.music_library.get_sonos_favorites()
        for fav in favs:
            resources = [
                {"uri": r.uri, "protocol_info": r.protocol_info}
                for r in (fav.resources or [])
            ]
            raw_meta = getattr(fav, "resource_meta_data", "") or ""
            fav_report.append(
                {
                    "title": fav.title,
                    "item_id": fav.item_id,
                    "parent_id": getattr(fav, "parent_id", None),
                    "didl_class": fav.__class__.__name__,
                    "resources": resources,
                    "parsed_meta": _parse_didl_summary(raw_meta),
                }
            )
    except Exception as exc:
        report["favorites_error"] = f"{type(exc).__name__}: {exc}"
    report["sonos_favorites"] = fav_report

    # 5. MusicService inspection (Amazon Music)
    ms_info: dict[str, Any] = {}
    try:
        all_names = MusicService.get_all_music_services_names()
        ms_info["total_services"] = len(all_names)
        ms_info["contains_amazon_music"] = "Amazon Music" in all_names
        ms_info["sample_services"] = sorted(
            [n for n in all_names if any(k in n.lower() for k in ("amazon", "spotify", "tunein", "apple", "deezer"))]
        )
        store = EncryptedFileTokenStore()
        amz = MusicService("Amazon Music", token_store=store, device=s)
        ms_info["amazon"] = {
            "service_id": amz.service_id,
            "service_type": amz.service_type,
            "auth_type": amz.auth_type,
            "version": amz.version,
            "capabilities": amz.capabilities,
            "container_type": amz.container_type,
            "secure_uri": amz.secure_uri,
            "desc": amz.desc,
            "presentation_map_uri": amz.presentation_map_uri,
            "manifest_uri": amz.manifest_uri,
            "available_search_categories": _safe_call(
                "available_search_categories", lambda: amz.available_search_categories
            ),
            "has_token": store.has_token(amz.service_id, s.household_id),
        }
        # Probe unauthenticated search behavior
        if not ms_info["amazon"]["has_token"]:
            ms_info["amazon"]["unauth_search_probe"] = _safe_call(
                "unauth_search", lambda: amz.search("playlists", "Weihnachten", count=1)
            )
    except Exception as exc:
        ms_info["error"] = f"{type(exc).__name__}: {exc}"
    report["music_services"] = ms_info

    # 6. UPnP event subscription probe (soco.events stdlib listener)
    ev_report: dict[str, Any] = {}
    sub = None
    sub_rc = None
    try:
        sub = s.avTransport.subscribe(requested_timeout=60)
        sub_rc = s.renderingControl.subscribe(requested_timeout=60)
        received_av = None
        try:
            received_av = sub.events.get(timeout=3.0)
        except Exception:
            received_av = None
        received_rc = None
        try:
            received_rc = sub_rc.events.get(timeout=3.0)
        except Exception:
            received_rc = None
        ev_report = {
            "ok": True,
            "listener_address": events.event_listener.address,
            "av_transport_initial_event": received_av is not None,
            "av_transport_vars": sorted(received_av.variables.keys()) if received_av else [],
            "rendering_control_initial_event": received_rc is not None,
            "rendering_control_vars": sorted(received_rc.variables.keys()) if received_rc else [],
        }
    except Exception as exc:
        ev_report = {"ok": False, "error_type": type(exc).__name__, "error": str(exc)}
    finally:
        for item in (sub, sub_rc):
            if item is not None:
                try:
                    item.unsubscribe()
                except Exception:
                    pass
        try:
            events.event_listener.stop()
        except Exception:
            pass
    report["upnp_events_probe"] = ev_report

    print(json.dumps(report, indent=2, ensure_ascii=False, default=str))
    return 0


def cmd_amazon_begin(speaker_ip: str) -> int:
    s = SoCo(speaker_ip)
    store = EncryptedFileTokenStore()
    amz = MusicService("Amazon Music", token_store=store, device=s)
    reg_url = amz.begin_authentication()
    pending_path = save_pending_auth(
        {
            "reg_url": reg_url,
            "link_code": amz.link_code,
            "link_device_id": amz.link_device_id,
            "household_id": s.household_id,
            "service_id": amz.service_id,
            "speaker_ip": speaker_ip,
        }
    )
    print(
        json.dumps(
            {
                "ok": True,
                "reg_url": reg_url,
                "link_code": amz.link_code,
                "link_device_id_present": bool(amz.link_device_id),
                "pending_file": str(pending_path),
                "config_dir": str(DEFAULT_CONFIG_DIR),
            },
            indent=2,
            ensure_ascii=False,
        )
    )
    return 0


def _try_playlist_playback(s: SoCo, amz: MusicService, playlist: Any) -> dict[str, Any]:
    attempts: list[dict[str, Any]] = []
    initial_vol = s.volume
    initial_state = s.get_current_transport_info().get("current_transport_state")
    if initial_state == "PLAYING":
        return {"skipped": True, "reason": "Speaker is currently PLAYING"}

    def _check_playing(label: str) -> dict[str, Any]:
        time.sleep(3.5)
        tinfo = s.get_current_transport_info()
        track = s.get_current_track_info()
        state = tinfo.get("current_transport_state")
        return {
            "attempt": label,
            "transport_state": state,
            "track": {
                "title": track.get("title"),
                "artist": track.get("artist"),
                "album": track.get("album"),
                "album_art": track.get("album_art"),
                "duration": track.get("duration"),
                "uri": track.get("uri"),
            },
            "ok": state in ("PLAYING", "TRANSITIONING"),
        }

    try:
        s.volume = 12

        # Attempt 1: direct SoCo add_to_queue(playlist)
        try:
            s.clear_queue()
            pos = s.add_to_queue(playlist)
            s.play_from_queue(pos - 1)
            res = _check_playing("direct_add_to_queue")
            attempts.append(res)
            if res["ok"]:
                return {"ok": True, "strategy": "direct_add_to_queue", "attempts": attempts}
        except Exception as exc:
            attempts.append({"attempt": "direct_add_to_queue", "ok": False, "error": f"{type(exc).__name__}: {exc}"})

        # Attempt 2: AppLink token descriptor + DidlPlaylistContainer
        try:
            token_desc = f"SA_RINCON{amz.service_type}_X_#Svc{amz.service_type}-0-Token"
            container = DidlPlaylistContainer(
                title=playlist.title,
                parent_id="0",
                item_id=playlist.item_id,
                desc=token_desc,
                resources=playlist.resources,
            )
            s.clear_queue()
            meta = to_didl_string(container)
            resp = s.avTransport.AddURIToQueue(
                [
                    ("InstanceID", 0),
                    ("EnqueuedURI", playlist.resources[0].uri),
                    ("EnqueuedURIMetaData", meta),
                    ("DesiredFirstTrackNumberEnqueued", 0),
                    ("EnqueueAsNext", 0),
                ]
            )
            s.play_from_queue(int(resp["FirstTrackNumberEnqueued"]) - 1)
            res = _check_playing("applink_desc_didl_playlist_container")
            attempts.append(res)
            if res["ok"]:
                return {"ok": True, "strategy": "applink_desc_didl_playlist_container", "attempts": attempts}
        except Exception as exc:
            attempts.append(
                {
                    "attempt": "applink_desc_didl_playlist_container",
                    "ok": False,
                    "error": f"{type(exc).__name__}: {exc}",
                }
            )

        # Attempt 3: Expand playlist tracks via get_metadata(playlist) and enqueue MSTracks
        try:
            items = amz.get_metadata(playlist, index=0, count=20)
            tracks = [it for it in items if hasattr(it, "resources") and it.resources]
            s.clear_queue()
            added = 0
            for tr in tracks[:5]:
                tr.desc = f"SA_RINCON{amz.service_type}_X_#Svc{amz.service_type}-0-Token"
                s.add_to_queue(tr)
                added += 1
            if added > 0:
                s.play_from_queue(0)
            res = _check_playing("expand_tracks_token_desc")
            res["tracks_returned"] = len(items)
            res["tracks_added"] = added
            attempts.append(res)
            if res["ok"]:
                return {"ok": True, "strategy": "expand_tracks_token_desc", "attempts": attempts}
        except Exception as exc:
            attempts.append(
                {
                    "attempt": "expand_tracks_token_desc",
                    "ok": False,
                    "error": f"{type(exc).__name__}: {exc}",
                }
            )

        # Attempt 4: Expand playlist tracks using default music_service desc
        try:
            items = amz.get_metadata(playlist, index=0, count=20)
            tracks = [it for it in items if hasattr(it, "resources") and it.resources]
            s.clear_queue()
            added = 0
            for tr in tracks[:5]:
                s.add_to_queue(tr)
                added += 1
            if added > 0:
                s.play_from_queue(0)
            res = _check_playing("expand_tracks_default_desc")
            res["tracks_returned"] = len(items)
            res["tracks_added"] = added
            attempts.append(res)
            if res["ok"]:
                return {"ok": True, "strategy": "expand_tracks_default_desc", "attempts": attempts}
        except Exception as exc:
            attempts.append(
                {
                    "attempt": "expand_tracks_default_desc",
                    "ok": False,
                    "error": f"{type(exc).__name__}: {exc}",
                }
            )

        # Attempt 5: Album/other note - keep DidlMusicAlbum imported for future tests
        _ = DidlMusicAlbum
        return {"ok": False, "attempts": attempts}
    finally:
        try:
            s.stop()
        except Exception:
            pass
        try:
            s.volume = int(initial_vol)
        except Exception:
            pass


def cmd_amazon_complete(speaker_ip: str) -> int:
    pending = load_pending_auth()
    if not pending.get("link_code"):
        print(json.dumps({"ok": False, "error": "No pending AppLink auth state found. Run amazon-begin first."}))
        return 2

    s = SoCo(speaker_ip)
    store = EncryptedFileTokenStore()
    amz = MusicService("Amazon Music", token_store=store, device=s)
    try:
        amz.complete_authentication(
            link_code=pending["link_code"],
            link_device_id=pending.get("link_device_id"),
        )
    except MusicServiceAuthException as exc:
        print(json.dumps({"ok": False, "error": f"complete_authentication failed: {exc}"}))
        return 1

    clear_pending_auth()

    # Fresh instance simulating process restart
    fresh_store = EncryptedFileTokenStore()
    fresh_amz = MusicService("Amazon Music", token_store=fresh_store, device=s)
    categories = fresh_amz.available_search_categories

    result: dict[str, Any] = {
        "ok": True,
        "token_persisted": fresh_store.has_token(fresh_amz.service_id, s.household_id),
        "available_search_categories": categories,
        "root_browse": [],
        "search_probes": {},
    }

    try:
        root_items = fresh_amz.get_metadata("root", index=0, count=25)
        result["root_browse"] = [
            {"title": getattr(i, "title", None), "id": getattr(i, "id", None), "type": i.__class__.__name__}
            for i in root_items
        ]
    except Exception as exc:
        result["root_browse_error"] = f"{type(exc).__name__}: {exc}"

    playlists = []
    for cat in categories:
        try:
            items = fresh_amz.search(cat, "Weihnachten", count=10)
            result["search_probes"][cat] = {
                "count": len(items),
                "sample": [
                    {
                        "title": getattr(i, "title", None),
                        "id": getattr(i, "id", None),
                        "type": i.__class__.__name__,
                        "uri": getattr(i, "uri", None),
                    }
                    for i in items[:5]
                ],
            }
            if cat == "playlists":
                playlists = list(items)
        except Exception as exc:
            result["search_probes"][cat] = {"error": f"{type(exc).__name__}: {exc}"}

    if playlists:
        result["playback_verification"] = _try_playlist_playback(s, fresh_amz, playlists[0])
    else:
        result["playback_verification"] = {"ok": False, "error": "No playlists returned"}

    print(json.dumps(result, indent=2, ensure_ascii=False, default=str))
    return 0 if result.get("playback_verification", {}).get("ok") else 1


def main() -> int:
    parser = argparse.ArgumentParser(description="Phase 1 Sonos & Amazon Music feasibility probe")
    parser.add_argument("--ip", default=DEFAULT_SPEAKER_IP, help="Sonos speaker IP")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_probe = sub.add_parser("probe", help="Run non-destructive hardware and SoCo probe")
    p_probe.add_argument("--skip-playback", action="store_true", help="Skip direct MP3 playback test")

    sub.add_parser("amazon-begin", help="Start Amazon Music AppLink authentication")
    sub.add_parser("amazon-complete-and-verify", help="Complete AppLink auth and verify search + playback")

    args = parser.parse_args()
    if args.cmd == "probe":
        return cmd_probe(args.ip, args.skip_playback)
    if args.cmd == "amazon-begin":
        return cmd_amazon_begin(args.ip)
    if args.cmd == "amazon-complete-and-verify":
        return cmd_amazon_complete(args.ip)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
