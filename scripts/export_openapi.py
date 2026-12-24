"""Export FastAPI OpenAPI schema to docs/openapi.json without contacting live devices."""

from __future__ import annotations

import json
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT / "backend"))

from app.config import Settings  # noqa: E402
from app.main import create_app  # noqa: E402


def main() -> int:
    with tempfile.TemporaryDirectory(prefix="sonos-openapi-") as tmp:
        tmp_path = Path(tmp)
        settings = Settings(
            SONOS_API_TOKEN="openapi-export-placeholder",
            SONOS_CONFIG_DIR=tmp_path / "cfg",
            SONOS_DB_PATH=tmp_path / "state.db",
            SONOS_LOCAL_MEDIA_DIR=tmp_path / "music",
            SONOS_ENABLE_UPNP_EVENTS=False,
            SONOS_ENABLE_BACKGROUND_POLLING=False,
        )
        app = create_app(settings=settings)
        schema = app.openapi()
        if app.state.container is not None:
            app.state.container.db.close()

    out_path = REPO_ROOT / "docs" / "openapi.json"
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(
        json.dumps(schema, indent=2, ensure_ascii=False, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    print(f"Wrote OpenAPI schema to {out_path} ({len(schema.get('paths', {}))} paths)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
