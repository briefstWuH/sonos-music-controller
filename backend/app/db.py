"""Thread-safe SQLite database in WAL mode for application persistence."""

from __future__ import annotations

import json
import os
import sqlite3
import threading
import uuid
from datetime import UTC, datetime
from pathlib import Path
from typing import Any


def _utc_now_iso() -> str:
    return datetime.now(UTC).isoformat()


class Database:
    """SQLite WAL storage for devices, favorites, radio, recents, settings, and playlists."""

    def __init__(self, db_path: Path | str) -> None:
        self.db_path = Path(db_path).expanduser()
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        try:
            os.chmod(self.db_path.parent, 0o700)
        except OSError:
            pass
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(str(self.db_path), check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        try:
            os.chmod(self.db_path, 0o600)
        except OSError:
            pass
        self._init_schema()

    def _init_schema(self) -> None:
        with self._lock:
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute("PRAGMA foreign_keys=ON;")
            self._conn.execute("PRAGMA busy_timeout=5000;")
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS manual_devices (
                    id TEXT PRIMARY KEY,
                    ip_address TEXT NOT NULL UNIQUE,
                    room_name TEXT,
                    created_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS custom_favorites (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    subtitle TEXT,
                    kind TEXT NOT NULL,
                    uri TEXT,
                    album_art_url TEXT,
                    playable INTEGER NOT NULL DEFAULT 1,
                    is_quick_tile INTEGER NOT NULL DEFAULT 0,
                    item_id TEXT,
                    item_type TEXT,
                    service TEXT,
                    meta TEXT,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS radio_stations (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    stream_url TEXT NOT NULL UNIQUE,
                    logo_url TEXT,
                    genre TEXT,
                    source TEXT NOT NULL DEFAULT 'custom',
                    last_ok INTEGER,
                    last_error TEXT,
                    content_type TEXT,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS recent_plays (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    subtitle TEXT,
                    kind TEXT NOT NULL,
                    service TEXT,
                    item_id TEXT,
                    item_type TEXT,
                    uri TEXT,
                    album_art_url TEXT,
                    played_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS saved_playlists (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    items_json TEXT NOT NULL,
                    created_at TEXT NOT NULL
                );
                """
            )
            self._conn.commit()

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    def get_journal_mode(self) -> str:
        with self._lock:
            row = self._conn.execute("PRAGMA journal_mode;").fetchone()
            return str(row[0]).lower() if row else ""

    # --- manual_devices ---

    def list_manual_devices(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT id, ip_address, room_name, created_at FROM manual_devices "
                "ORDER BY created_at"
            ).fetchall()
            return [dict(row) for row in rows]

    def upsert_manual_device(
        self, ip_address: str, room_name: str | None = None, device_id: str | None = None
    ) -> dict[str, Any]:
        now = _utc_now_iso()
        with self._lock:
            existing = self._conn.execute(
                "SELECT id, ip_address, room_name, created_at FROM manual_devices "
                "WHERE ip_address = ?",
                (ip_address,),
            ).fetchone()
            if existing:
                new_id = device_id or existing["id"]
                new_room = room_name if room_name is not None else existing["room_name"]
                if new_id != existing["id"]:
                    self._conn.execute(
                        "DELETE FROM manual_devices WHERE ip_address = ?", (ip_address,)
                    )
                    self._conn.execute(
                        "INSERT INTO manual_devices (id, ip_address, room_name, created_at) "
                        "VALUES (?, ?, ?, ?)",
                        (new_id, ip_address, new_room, existing["created_at"]),
                    )
                else:
                    self._conn.execute(
                        "UPDATE manual_devices SET room_name = ? WHERE ip_address = ?",
                        (new_room, ip_address),
                    )
                self._conn.commit()
                return {
                    "id": new_id,
                    "ip_address": ip_address,
                    "room_name": new_room,
                    "created_at": existing["created_at"],
                }
            new_id = device_id or f"manual:{ip_address}"
            self._conn.execute(
                "INSERT INTO manual_devices (id, ip_address, room_name, created_at) "
                "VALUES (?, ?, ?, ?)",
                (new_id, ip_address, room_name, now),
            )
            self._conn.commit()
            return {
                "id": new_id,
                "ip_address": ip_address,
                "room_name": room_name,
                "created_at": now,
            }

    def delete_manual_device(self, device_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT id, ip_address, room_name, created_at FROM manual_devices "
                "WHERE id = ? OR ip_address = ?",
                (device_id, device_id),
            ).fetchone()
            if not row:
                return None
            self._conn.execute("DELETE FROM manual_devices WHERE id = ?", (row["id"],))
            self._conn.commit()
            return dict(row)

    # --- custom_favorites ---

    @staticmethod
    def _row_to_fav(row: sqlite3.Row) -> dict[str, Any]:
        return {
            "id": row["id"],
            "source": "custom",
            "title": row["title"],
            "subtitle": row["subtitle"],
            "kind": row["kind"],
            "uri": row["uri"],
            "album_art_url": row["album_art_url"],
            "playable": bool(row["playable"]),
            "is_quick_tile": bool(row["is_quick_tile"]),
            "item_id": row["item_id"],
            "item_type": row["item_type"],
            "service": row["service"],
            "meta": row["meta"],
        }

    def list_custom_favorites(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM custom_favorites ORDER BY is_quick_tile DESC, created_at DESC"
            ).fetchall()
            return [self._row_to_fav(row) for row in rows]

    def get_custom_favorite(self, fav_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM custom_favorites WHERE id = ?", (fav_id,)
            ).fetchone()
            return self._row_to_fav(row) if row else None

    def create_custom_favorite(self, data: dict[str, Any]) -> dict[str, Any]:
        fav_id = f"fav-{uuid.uuid4().hex[:12]}"
        now = _utc_now_iso()
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO custom_favorites (
                    id, title, subtitle, kind, uri, album_art_url, playable,
                    is_quick_tile, item_id, item_type, service, meta, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    fav_id,
                    data["title"],
                    data.get("subtitle"),
                    data.get("kind", "stream"),
                    data.get("uri"),
                    data.get("album_art_url"),
                    1 if data.get("playable", True) else 0,
                    1 if data.get("is_quick_tile", False) else 0,
                    data.get("item_id"),
                    data.get("item_type"),
                    data.get("service"),
                    data.get("meta"),
                    now,
                    now,
                ),
            )
            self._conn.commit()
            return self.get_custom_favorite(fav_id) or {}

    def update_custom_favorite(self, fav_id: str, updates: dict[str, Any]) -> dict[str, Any] | None:
        allowed = {
            "title",
            "subtitle",
            "kind",
            "uri",
            "album_art_url",
            "playable",
            "is_quick_tile",
            "item_id",
            "item_type",
            "service",
            "meta",
        }
        filtered = {k: v for k, v in updates.items() if k in allowed}
        with self._lock:
            if not self.get_custom_favorite(fav_id):
                return None
            if not filtered:
                return self.get_custom_favorite(fav_id)
            assignments = []
            values: list[Any] = []
            for key, val in filtered.items():
                assignments.append(f"{key} = ?")
                if key in {"playable", "is_quick_tile"}:
                    values.append(1 if val else 0)
                else:
                    values.append(val)
            assignments.append("updated_at = ?")
            values.append(_utc_now_iso())
            values.append(fav_id)
            self._conn.execute(
                f"UPDATE custom_favorites SET {', '.join(assignments)} WHERE id = ?",
                values,
            )
            self._conn.commit()
            return self.get_custom_favorite(fav_id)

    def delete_custom_favorite(self, fav_id: str) -> bool:
        with self._lock:
            cur = self._conn.execute("DELETE FROM custom_favorites WHERE id = ?", (fav_id,))
            self._conn.commit()
            return cur.rowcount > 0

    # --- radio_stations ---

    @staticmethod
    def _row_to_radio(row: sqlite3.Row) -> dict[str, Any]:
        last_ok: bool | None = None
        if row["last_ok"] is not None:
            last_ok = bool(row["last_ok"])
        return {
            "id": row["id"],
            "name": row["name"],
            "stream_url": row["stream_url"],
            "logo_url": row["logo_url"],
            "genre": row["genre"],
            "source": row["source"],
            "last_ok": last_ok,
            "last_error": row["last_error"],
            "content_type": row["content_type"],
        }

    def list_radio_stations(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM radio_stations ORDER BY name COLLATE NOCASE"
            ).fetchall()
            return [self._row_to_radio(row) for row in rows]

    def get_radio_station(self, station_id: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM radio_stations WHERE id = ?", (station_id,)
            ).fetchone()
            return self._row_to_radio(row) if row else None

    def get_radio_by_url(self, stream_url: str) -> dict[str, Any] | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT * FROM radio_stations WHERE stream_url = ?", (stream_url,)
            ).fetchone()
            return self._row_to_radio(row) if row else None

    def create_radio_station(self, data: dict[str, Any]) -> dict[str, Any]:
        station_id = f"rad-{uuid.uuid4().hex[:12]}"
        now = _utc_now_iso()
        last_ok = data.get("last_ok")
        last_ok_int = None if last_ok is None else (1 if last_ok else 0)
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO radio_stations (
                    id, name, stream_url, logo_url, genre, source,
                    last_ok, last_error, content_type, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    station_id,
                    data["name"],
                    data["stream_url"],
                    data.get("logo_url"),
                    data.get("genre"),
                    data.get("source", "custom"),
                    last_ok_int,
                    data.get("last_error"),
                    data.get("content_type"),
                    now,
                    now,
                ),
            )
            self._conn.commit()
            return self.get_radio_station(station_id) or {}

    def update_radio_station(
        self, station_id: str, updates: dict[str, Any]
    ) -> dict[str, Any] | None:
        allowed = {
            "name",
            "stream_url",
            "logo_url",
            "genre",
            "source",
            "last_ok",
            "last_error",
            "content_type",
        }
        filtered = {k: v for k, v in updates.items() if k in allowed}
        with self._lock:
            if not self.get_radio_station(station_id):
                return None
            if not filtered:
                return self.get_radio_station(station_id)
            assignments = []
            values: list[Any] = []
            for key, val in filtered.items():
                assignments.append(f"{key} = ?")
                if key == "last_ok":
                    values.append(None if val is None else (1 if val else 0))
                else:
                    values.append(val)
            assignments.append("updated_at = ?")
            values.append(_utc_now_iso())
            values.append(station_id)
            self._conn.execute(
                f"UPDATE radio_stations SET {', '.join(assignments)} WHERE id = ?",
                values,
            )
            self._conn.commit()
            return self.get_radio_station(station_id)

    def delete_radio_station(self, station_id: str) -> bool:
        with self._lock:
            cur = self._conn.execute("DELETE FROM radio_stations WHERE id = ?", (station_id,))
            self._conn.commit()
            return cur.rowcount > 0

    # --- recent_plays ---

    def add_recent_play(
        self,
        *,
        title: str,
        kind: str,
        subtitle: str | None = None,
        service: str | None = None,
        item_id: str | None = None,
        item_type: str | None = None,
        uri: str | None = None,
        album_art_url: str | None = None,
        max_entries: int = 100,
    ) -> dict[str, Any]:
        rec_id = f"rec-{uuid.uuid4().hex[:12]}"
        played_at = _utc_now_iso()
        with self._lock:
            # Deduplicate consecutive identical item
            if item_id:
                self._conn.execute(
                    "DELETE FROM recent_plays WHERE service IS ? AND item_id = ?",
                    (service, item_id),
                )
            elif uri:
                self._conn.execute("DELETE FROM recent_plays WHERE uri = ?", (uri,))
            self._conn.execute(
                """
                INSERT INTO recent_plays (
                    id, title, subtitle, kind, service, item_id, item_type,
                    uri, album_art_url, played_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    rec_id,
                    title,
                    subtitle,
                    kind,
                    service,
                    item_id,
                    item_type,
                    uri,
                    album_art_url,
                    played_at,
                ),
            )
            self._conn.execute(
                """
                DELETE FROM recent_plays WHERE id NOT IN (
                    SELECT id FROM recent_plays ORDER BY played_at DESC LIMIT ?
                )
                """,
                (max_entries,),
            )
            self._conn.commit()
        return {
            "id": rec_id,
            "title": title,
            "subtitle": subtitle,
            "kind": kind,
            "service": service,
            "item_id": item_id,
            "item_type": item_type,
            "uri": uri,
            "album_art_url": album_art_url,
            "played_at": played_at,
        }

    def list_recent_plays(self, limit: int = 20) -> list[dict[str, Any]]:
        safe_limit = max(1, min(100, int(limit)))
        with self._lock:
            rows = self._conn.execute(
                "SELECT * FROM recent_plays ORDER BY played_at DESC LIMIT ?", (safe_limit,)
            ).fetchall()
            return [dict(row) for row in rows]

    # --- settings ---

    def get_setting(self, key: str, default: str | None = None) -> str | None:
        with self._lock:
            row = self._conn.execute("SELECT value FROM settings WHERE key = ?", (key,)).fetchone()
            return str(row["value"]) if row else default

    def set_setting(self, key: str, value: str) -> None:
        now = _utc_now_iso()
        with self._lock:
            self._conn.execute(
                """
                INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET
                    value = excluded.value,
                    updated_at = excluded.updated_at
                """,
                (key, value, now),
            )
            self._conn.commit()

    # --- saved_playlists ---

    def save_local_playlist(self, title: str, items: list[dict[str, Any]]) -> dict[str, Any]:
        playlist_id = f"lpl-{uuid.uuid4().hex[:12]}"
        created_at = _utc_now_iso()
        encoded = json.dumps(items, ensure_ascii=False)
        with self._lock:
            self._conn.execute(
                "INSERT INTO saved_playlists (id, title, items_json, created_at) "
                "VALUES (?, ?, ?, ?)",
                (playlist_id, title, encoded, created_at),
            )
            self._conn.commit()
        return {
            "id": playlist_id,
            "title": title,
            "items": items,
            "created_at": created_at,
        }

    def list_local_playlists(self) -> list[dict[str, Any]]:
        with self._lock:
            rows = self._conn.execute(
                "SELECT id, title, items_json, created_at FROM saved_playlists "
                "ORDER BY created_at DESC"
            ).fetchall()
            out = []
            for row in rows:
                out.append(
                    {
                        "id": row["id"],
                        "title": row["title"],
                        "items": json.loads(row["items_json"]),
                        "created_at": row["created_at"],
                    }
                )
            return out
