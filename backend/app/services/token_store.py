"""Encrypted local storage for SoCo MusicService tokens and pending AppLink state."""

from __future__ import annotations

import json
import os
import tempfile
import threading
import time
from pathlib import Path
from typing import Any

from cryptography.fernet import Fernet, InvalidToken
from soco.music_services.token_store import TokenStoreBase

DEFAULT_CONFIG_DIR = Path.home() / ".config" / "sonos-music-controller"
KEY_FILENAME = "token.key"
TOKENS_FILENAME = "amazon_tokens.enc"
PENDING_AUTH_FILENAME = "pending_auth.enc"


def _ensure_secure_dir(config_dir: Path) -> None:
    config_dir.mkdir(parents=True, exist_ok=True)
    os.chmod(config_dir, 0o700)


def _atomic_write_bytes(target: Path, data: bytes, mode: int = 0o600) -> None:
    _ensure_secure_dir(target.parent)
    fd, tmp_name = tempfile.mkstemp(dir=target.parent, prefix=f".{target.name}.")
    try:
        os.chmod(tmp_name, mode)
        with os.fdopen(fd, "wb") as handle:
            handle.write(data)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(tmp_name, target)
        os.chmod(target, mode)
    except Exception:
        try:
            os.unlink(tmp_name)
        except OSError:
            pass
        raise


def _get_or_create_fernet(config_dir: Path) -> Fernet:
    _ensure_secure_dir(config_dir)
    key_path = config_dir / KEY_FILENAME
    if key_path.exists():
        key = key_path.read_bytes().strip()
        os.chmod(key_path, 0o600)
    else:
        key = Fernet.generate_key()
        _atomic_write_bytes(key_path, key, mode=0o600)
    return Fernet(key)


def _read_encrypted_json(config_dir: Path, filename: str) -> dict[str, Any]:
    target = config_dir / filename
    if not target.exists():
        return {}
    fernet = _get_or_create_fernet(config_dir)
    raw = target.read_bytes()
    if not raw:
        return {}
    try:
        decrypted = fernet.decrypt(raw)
    except InvalidToken as exc:
        raise ValueError(f"Failed to decrypt {filename}; key mismatch or corrupted file") from exc
    data = json.loads(decrypted.decode("utf-8"))
    if not isinstance(data, dict):
        raise ValueError(f"Unexpected payload structure in {filename}")
    return data


def _write_encrypted_json(config_dir: Path, filename: str, payload: dict[str, Any]) -> None:
    fernet = _get_or_create_fernet(config_dir)
    encoded = json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8")
    encrypted = fernet.encrypt(encoded)
    _atomic_write_bytes(config_dir / filename, encrypted, mode=0o600)


class EncryptedFileTokenStore(TokenStoreBase):
    """Fernet-encrypted file-backed implementation of SoCo's TokenStoreBase."""

    _lock = threading.RLock()

    def __init__(
        self,
        config_dir: Path | str | None = None,
        token_collection: str = "default",
    ) -> None:
        super().__init__(token_collection=token_collection)
        self.config_dir = Path(config_dir) if config_dir is not None else DEFAULT_CONFIG_DIR
        self.tokens_path = self.config_dir / TOKENS_FILENAME
        self.key_path = self.config_dir / KEY_FILENAME
        _ensure_secure_dir(self.config_dir)

    @staticmethod
    def _make_key(music_service_id: str, household_id: str) -> str:
        return f"{music_service_id}#{household_id}"

    def _load_all(self) -> dict[str, dict[str, list[str]]]:
        return _read_encrypted_json(self.config_dir, TOKENS_FILENAME)

    def _save_all(self, data: dict[str, dict[str, list[str]]]) -> None:
        _write_encrypted_json(self.config_dir, TOKENS_FILENAME, data)

    def save_token_pair(
        self, music_service_id: str, household_id: str, token_pair: list[str] | tuple[str, str]
    ) -> None:
        if len(token_pair) != 2 or not token_pair[0] or not token_pair[1]:
            raise ValueError("token_pair must contain two non-empty strings")
        with self._lock:
            store = self._load_all()
            collection = store.setdefault(self.token_collection, {})
            collection[self._make_key(music_service_id, household_id)] = [
                str(token_pair[0]),
                str(token_pair[1]),
            ]
            self._save_all(store)

    def load_token_pair(self, music_service_id: str, household_id: str) -> list[str]:
        with self._lock:
            store = self._load_all()
            return store.get(self.token_collection, {})[
                self._make_key(music_service_id, household_id)
            ]

    def has_token(self, music_service_id: str, household_id: str) -> bool:
        with self._lock:
            store = self._load_all()
            return self._make_key(music_service_id, household_id) in store.get(
                self.token_collection, {}
            )

    def has_any_token(self) -> bool:
        with self._lock:
            store = self._load_all()
            return bool(store.get(self.token_collection, {}))

    def clear_token(self, music_service_id: str, household_id: str) -> bool:
        with self._lock:
            store = self._load_all()
            collection = store.get(self.token_collection, {})
            key = self._make_key(music_service_id, household_id)
            if key not in collection:
                return False
            del collection[key]
            if not collection:
                store.pop(self.token_collection, None)
            self._save_all(store)
            return True

    def clear_all(self) -> None:
        with self._lock:
            store = self._load_all()
            if self.token_collection in store:
                store.pop(self.token_collection, None)
                self._save_all(store)
            elif self.tokens_path.exists():
                self.tokens_path.unlink()


_pending_lock = threading.RLock()


def save_pending_auth(
    data: dict[str, Any],
    config_dir: Path | str | None = None,
) -> Path:
    """Persist pending AppLink state encrypted on disk with 0600 permissions."""
    base = Path(config_dir) if config_dir is not None else DEFAULT_CONFIG_DIR
    payload = dict(data)
    payload.setdefault("created_at", time.time())
    with _pending_lock:
        _write_encrypted_json(base, PENDING_AUTH_FILENAME, payload)
    return base / PENDING_AUTH_FILENAME


def load_pending_auth(config_dir: Path | str | None = None) -> dict[str, Any]:
    """Load previously persisted pending AppLink state, or return empty dict."""
    base = Path(config_dir) if config_dir is not None else DEFAULT_CONFIG_DIR
    with _pending_lock:
        return _read_encrypted_json(base, PENDING_AUTH_FILENAME)


def clear_pending_auth(config_dir: Path | str | None = None) -> None:
    """Delete persisted pending AppLink state if present."""
    base = Path(config_dir) if config_dir is not None else DEFAULT_CONFIG_DIR
    target = base / PENDING_AUTH_FILENAME
    with _pending_lock:
        if target.exists():
            target.unlink()
