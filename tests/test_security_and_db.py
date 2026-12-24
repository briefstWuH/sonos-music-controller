"""Unit tests for logging redaction, security validators, HMAC signing, and SQLite DB."""

from __future__ import annotations

import logging
import sys
import time
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app.config import Settings  # noqa: E402
from app.db import Database  # noqa: E402
from app.errors import ApiError  # noqa: E402
from app.logging_config import RedactionFilter, redact_sensitive  # noqa: E402
from app.security import (  # noqa: E402
    SlidingWindowRateLimiter,
    normalize_artwork_value,
    sign_media_url,
    validate_artwork_url,
    validate_external_stream_url,
    validate_ip_address,
    verify_api_token,
    verify_media_signature,
    wrap_artwork_url,
)
from app.services.local_media_service import parse_byte_range  # noqa: E402
from app.services.sonos_manager import (  # noqa: E402
    balance_to_tuple,
    classify_favorite_uri,
    detect_source,
    flags_to_play_mode,
    parse_time_to_seconds,
    play_mode_to_flags,
    tuple_to_balance,
)


def test_logging_redaction() -> None:
    sample = (
        "Authorization: Bearer abc.def.ghi X-API-Key: topsecret123 "
        "url=https://x/y?token=MASTERTOK&sig=SIGVAL "
        '{"authToken":"AMZTOK","privateKey":"PRIVKEY","linkCode":"LC123","password":"PW"}'
    )
    redacted = redact_sensitive(sample)
    for secret in (
        "abc.def.ghi",
        "topsecret123",
        "MASTERTOK",
        "SIGVAL",
        "AMZTOK",
        "PRIVKEY",
        "LC123",
        "PW",
    ):
        assert secret not in redacted
    assert "[REDACTED]" in redacted

    record = logging.LogRecord(
        name="test",
        level=logging.INFO,
        pathname=__file__,
        lineno=1,
        msg="Token=%s",
        args=("?token=SECRET999",),
        exc_info=None,
    )
    assert RedactionFilter().filter(record) is True
    assert "SECRET999" not in record.getMessage()


def test_verify_api_token_and_fail_closed() -> None:
    verify_api_token("super-secret", "super-secret")
    with pytest.raises(ApiError) as exc_unauth:
        verify_api_token("wrong", "super-secret")
    assert exc_unauth.value.status_code == 401
    assert exc_unauth.value.code == "UNAUTHORIZED"

    with pytest.raises(ApiError) as exc_missing:
        verify_api_token(None, "super-secret")
    assert exc_missing.value.status_code == 401

    with pytest.raises(ApiError) as exc_unset:
        verify_api_token("anything", "")
    assert exc_unset.value.status_code == 503


def test_hmac_media_signing_roundtrip(tmp_path: Path) -> None:
    settings = Settings(
        SONOS_API_TOKEN="master-api-token",
        SONOS_CONFIG_DIR=tmp_path / "cfg",
        SONOS_DB_PATH=tmp_path / "state.db",
        SONOS_ENABLE_UPNP_EVENTS=False,
        SONOS_ENABLE_BACKGROUND_POLLING=False,
    )
    exp, sig = sign_media_url("track123", settings, ttl_seconds=60)
    assert verify_media_signature("track123", exp, sig, settings) is True
    assert verify_media_signature("other-track", exp, sig, settings) is False
    assert verify_media_signature("track123", exp, "0" * 64, settings) is False
    assert verify_media_signature("track123", int(time.time()) - 5, sig, settings) is False


def test_rate_limiter_sliding_window() -> None:
    limiter = SlidingWindowRateLimiter(max_requests=2, window_seconds=10.0)
    assert limiter.allow("1.2.3.4", now=100.0) is True
    assert limiter.allow("1.2.3.4", now=101.0) is True
    assert limiter.allow("1.2.3.4", now=102.0) is False
    assert limiter.allow("5.6.7.8", now=102.0) is True
    assert limiter.allow("1.2.3.4", now=111.0) is True


def test_ip_and_url_validators() -> None:
    assert validate_ip_address("192.168.1.50") == "192.168.1.50"
    assert validate_ip_address("::1") == "::1"
    for bad_ip in ("not-an-ip", "0.0.0.0", "224.0.0.1", ""):
        with pytest.raises(ApiError):
            validate_ip_address(bad_ip)

    public_dns = lambda _h: ["93.184.216.34"]  # noqa: E731
    private_dns = lambda _h: ["192.168.1.10"]  # noqa: E731
    metadata_dns = lambda _h: ["169.254.169.254"]  # noqa: E731

    assert (
        validate_external_stream_url("https://stream.example.com/live.mp3", resolver=public_dns)
        == "https://stream.example.com/live.mp3"
    )
    for bad_url in (
        "file:///etc/passwd",
        "ftp://example.com/a.mp3",
        "javascript:alert(1)",
        "http://localhost/stream",
        "http://127.0.0.1:8780/api/v1/health",
        "http://169.254.169.254/latest/meta-data/",
        "http://metadata.google.internal/computeMetadata/v1/",
        "http://192.168.1.50:1400/status",
        "https://user:pass@stream.example.com/live.mp3",
    ):
        with pytest.raises(ApiError):
            validate_external_stream_url(bad_url, resolver=public_dns)

    with pytest.raises(ApiError):
        validate_external_stream_url("https://rebind.example.com/s.mp3", resolver=private_dns)
    with pytest.raises(ApiError):
        validate_external_stream_url("https://meta.example.com/s.mp3", resolver=metadata_dns)


def test_artwork_ssrf_allowlist() -> None:
    allowed_ips = {"192.168.1.50"}
    allowed_hosts = ("m.media-amazon.com", "*.ssl-images-amazon.com")
    public_dns = lambda _h: ["52.94.236.248"]  # noqa: E731
    private_dns = lambda _h: ["10.0.0.5"]  # noqa: E731

    # Known Sonos speaker :1400/getaa allowed
    url, is_speaker = validate_artwork_url(
        "http://192.168.1.50:1400/getaa?s=1&u=abc",
        allowed_speaker_ips=allowed_ips,
        allowed_hosts=allowed_hosts,
    )
    assert is_speaker is True
    assert "/getaa" in url

    # Speaker IP wrong port or wrong path blocked
    for bad in (
        "http://192.168.1.50:8080/getaa?s=1",
        "http://192.168.1.50:1400/status/accounts",
        "http://192.168.1.99:1400/getaa?s=1",
    ):
        with pytest.raises(ApiError):
            validate_artwork_url(
                bad,
                allowed_speaker_ips=allowed_ips,
                allowed_hosts=allowed_hosts,
                resolver=public_dns,
            )

    # Allowlisted HTTPS host allowed
    ok_url, is_sp = validate_artwork_url(
        "https://images-na.ssl-images-amazon.com/images/I/cover.jpg",
        allowed_speaker_ips=allowed_ips,
        allowed_hosts=allowed_hosts,
        resolver=public_dns,
    )
    assert is_sp is False
    assert ok_url.startswith("https://")

    # External HTTP, unlisted host, metadata, DNS rebinding blocked
    for bad in (
        "http://m.media-amazon.com/cover.jpg",
        "https://evil.example.com/cover.jpg",
        "https://m.media-amazon.com:8443/cover.jpg",
        "https://169.254.169.254/latest/meta-data/",
    ):
        with pytest.raises(ApiError):
            validate_artwork_url(
                bad,
                allowed_speaker_ips=allowed_ips,
                allowed_hosts=allowed_hosts,
                resolver=public_dns,
            )
    with pytest.raises(ApiError):
        validate_artwork_url(
            "https://m.media-amazon.com/cover.jpg",
            allowed_speaker_ips=allowed_ips,
            allowed_hosts=allowed_hosts,
            resolver=private_dns,
        )


def test_artwork_normalization_and_helpers() -> None:
    dict_art = {"@requiresAuthentication": "false", "#text": "https://m.media-amazon.com/icon.svg"}
    assert normalize_artwork_value(dict_art) == "https://m.media-amazon.com/icon.svg"
    assert wrap_artwork_url(dict_art) == (
        "/api/v1/artwork?url=https%3A%2F%2Fm.media-amazon.com%2Ficon.svg"
    )
    assert wrap_artwork_url("/api/v1/local-media/cover/abc") == "/api/v1/local-media/cover/abc"
    assert wrap_artwork_url(None) is None

    for val in (-100, -50, -10, 0, 10, 50, 100):
        assert tuple_to_balance(balance_to_tuple(val)) == val
    assert balance_to_tuple(10) == (90, 100)
    assert tuple_to_balance((90, 100)) == 10
    assert balance_to_tuple(-10) == (100, 90)
    assert tuple_to_balance((100, 90)) == -10

    assert parse_time_to_seconds("0:02:29") == 149
    assert parse_time_to_seconds("NOT_IMPLEMENTED") == 0
    assert detect_source("x-sonosapi-hls-static:abc?sid=201&flags=40&sn=3") == "AMAZON_MUSIC"
    assert detect_source("x-sonosapi-stream:s123?sid=303") == "TUNEIN"
    assert detect_source("http://192.168.1.100:8780/api/v1/local-media/stream/abc") == "LOCAL"
    assert detect_source("x-rincon-cpcontainer:123?sid=2") == "SPOTIFY"

    for shuffle in (False, True):
        for repeat in ("OFF", "ALL", "ONE"):
            mode = flags_to_play_mode(shuffle, repeat)
            assert play_mode_to_flags(mode) == (shuffle, repeat)

    assert classify_favorite_uri(None) == ("other", False, None)
    assert classify_favorite_uri("x-sonosapi-stream:s24895?sid=303") == ("stream", True, "tunein")
    assert classify_favorite_uri("x-rincon-cpcontainer:abc?sid=2") == ("container", True, "spotify")

    assert parse_byte_range(None, 100) is None
    assert parse_byte_range("bytes=0-9", 100) == (0, 9)
    assert parse_byte_range("bytes=10-", 100) == (10, 99)
    assert parse_byte_range("bytes=-5", 100) == (95, 99)
    with pytest.raises(ApiError):
        parse_byte_range("bytes=200-300", 100)


def test_sqlite_db_wal_and_crud(tmp_path: Path) -> None:
    db = Database(tmp_path / "state.db")
    try:
        assert db.get_journal_mode() == "wal"

        dev = db.upsert_manual_device("192.168.1.50", "Wohnzimmer", device_id="RINCON_1")
        assert dev["id"] == "RINCON_1"
        assert len(db.list_manual_devices()) == 1
        assert db.delete_manual_device("RINCON_1") is not None
        assert db.list_manual_devices() == []

        fav = db.create_custom_favorite(
            {
                "title": "Test Fav",
                "kind": "stream",
                "uri": "https://ex.com/s.mp3",
                "is_quick_tile": True,
            }
        )
        assert fav["is_quick_tile"] is True
        updated = db.update_custom_favorite(fav["id"], {"title": "Renamed", "is_quick_tile": False})
        assert updated is not None and updated["title"] == "Renamed"
        assert db.delete_custom_favorite(fav["id"]) is True

        rad = db.create_radio_station({"name": "Test FM", "stream_url": "https://ex.com/radio.mp3"})
        assert db.get_radio_by_url("https://ex.com/radio.mp3")["id"] == rad["id"]
        assert db.update_radio_station(rad["id"], {"last_ok": True})["last_ok"] is True
        assert db.delete_radio_station(rad["id"]) is True

        db.add_recent_play(title="Song A", kind="track", service="amazon", item_id="t1")
        db.add_recent_play(title="Song B", kind="track", service="amazon", item_id="t2")
        db.add_recent_play(title="Song A", kind="track", service="amazon", item_id="t1")
        recents = db.list_recent_plays(limit=10)
        assert len(recents) == 2
        assert recents[0]["item_id"] == "t1"

        db.set_setting("default_device", "RINCON_1")
        assert db.get_setting("default_device") == "RINCON_1"

        pl = db.save_local_playlist("Evening Mix", [{"title": "Track 1"}])
        listed = db.list_local_playlists()
        assert len(listed) == 1 and listed[0]["id"] == pl["id"]
    finally:
        db.close()
