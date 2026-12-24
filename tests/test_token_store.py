"""Unit tests for EncryptedFileTokenStore and pending AppLink persistence."""

from __future__ import annotations

import stat
import sys
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app.services.token_store import (  # noqa: E402
    EncryptedFileTokenStore,
    clear_pending_auth,
    load_pending_auth,
    save_pending_auth,
)


def test_token_store_roundtrip_and_encryption(tmp_path: Path) -> None:
    cfg = tmp_path / "cfg"
    store = EncryptedFileTokenStore(config_dir=cfg)

    assert not store.has_any_token()
    assert not store.has_token("201", "Sonos_HH123")

    secret_token = "SECRET-AUTH-TOKEN-VALUE-12345"
    secret_key = "SECRET-PRIVATE-KEY-VALUE-67890"
    store.save_token_pair("201", "Sonos_HH123", (secret_token, secret_key))

    assert store.has_any_token()
    assert store.has_token("201", "Sonos_HH123")
    assert store.load_token_pair("201", "Sonos_HH123") == [secret_token, secret_key]

    # Verify permissions (0700 dir, 0600 files)
    assert stat.S_IMODE(cfg.stat().st_mode) == 0o700
    assert stat.S_IMODE(store.key_path.stat().st_mode) == 0o600
    assert stat.S_IMODE(store.tokens_path.stat().st_mode) == 0o600

    # Verify secrets are NOT stored in plaintext
    raw_bytes = store.tokens_path.read_bytes()
    assert secret_token.encode() not in raw_bytes
    assert secret_key.encode() not in raw_bytes

    # Cross-instance reload simulates process restart
    reloaded = EncryptedFileTokenStore(config_dir=cfg)
    assert reloaded.load_token_pair("201", "Sonos_HH123") == [secret_token, secret_key]

    # Clear single token
    assert reloaded.clear_token("201", "Sonos_HH123") is True
    assert reloaded.clear_token("201", "Sonos_HH123") is False
    assert not reloaded.has_any_token()


def test_token_store_validation(tmp_path: Path) -> None:
    store = EncryptedFileTokenStore(config_dir=tmp_path / "cfg")
    with pytest.raises(ValueError):
        store.save_token_pair("201", "hh", ("only-one",))
    with pytest.raises(ValueError):
        store.save_token_pair("201", "hh", ("", "key"))


def test_token_store_collection_isolation(tmp_path: Path) -> None:
    cfg = tmp_path / "cfg"
    s1 = EncryptedFileTokenStore(config_dir=cfg, token_collection="a")
    s2 = EncryptedFileTokenStore(config_dir=cfg, token_collection="b")
    s1.save_token_pair("201", "hh", ("tok-a", "key-a"))
    assert s1.has_token("201", "hh")
    assert not s2.has_token("201", "hh")
    s1.clear_all()
    assert not s1.has_any_token()


def test_pending_auth_roundtrip_and_encryption(tmp_path: Path) -> None:
    cfg = tmp_path / "cfg"
    assert load_pending_auth(cfg) == {}

    path = save_pending_auth(
        {
            "reg_url": "https://example.invalid/link",
            "link_code": "LINKCODE-XYZ",
            "link_device_id": "DEV-ID-123",
            "household_id": "Sonos_HH123",
        },
        config_dir=cfg,
    )
    assert stat.S_IMODE(path.stat().st_mode) == 0o600
    assert b"LINKCODE-XYZ" not in path.read_bytes()

    loaded = load_pending_auth(cfg)
    assert loaded["link_code"] == "LINKCODE-XYZ"
    assert loaded["link_device_id"] == "DEV-ID-123"
    assert loaded["reg_url"] == "https://example.invalid/link"
    assert "created_at" in loaded

    clear_pending_auth(cfg)
    assert not path.exists()
    assert load_pending_auth(cfg) == {}
