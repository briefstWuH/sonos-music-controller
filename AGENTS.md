# AGENTS.md – Entwicklerhinweise für KI-Agenten

## Repository-Regeln
- **Keine Geheimnisse committen:** Niemals `.env`, `*.key`, `*.enc`, `*.jks`, `local.properties` oder Tokens in Git aufnehmen oder in Logs ausgeben.
- **Lokale Konfigurationspfade:** Alle Laufzeit-Geheimnisse und SQLite-Daten liegen außerhalb des Repos unter `~/.config/sonos-music-controller/` (`0700`, Dateien `0600`).
- **Bestehende Dienste schützen:** Ports `3000`, `3006`, `8000`, `8080`, `8123`, `8443`, `8444`, `8446`, `8447`, `8484`, `8718`, `8720`, `8765`, `32400` auf diesem Host nicht belegen oder verändern. Dieser Dienst nutzt `8780` lokal und Tailscale Serve `:8448` (nur Tailnet, kein Funnel).
- **Sonos-Firmware unverändert lassen.** Keine DRM-Umgehung oder Stream-Extraktion.

## Architektur & Konventionen
- Backend: Python 3.13 (`backend/.venv`), FastAPI, Pydantic v2, `soco==0.33.2`. Alle blockierenden SoCo-Aufrufe laufen über `asyncio.to_thread` mit Timeouts.
- Tests (`tests/`) müssen ohne Live-Lautsprecher laufen (SoCo/Amazon mocken). Live-Hardwaretests gehören in `scripts/live_e2e_verify.py`.
- API-Vertrag: Änderungen an Endpoints oder DTOs zuerst in `docs/api-contract.md` anpassen, danach `backend/app/models.py`, `scripts/export_openapi.py` (`docs/openapi.json`) und `android/.../Dtos.kt` synchron halten.
- Android: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, Kotlin 2.1, Jetpack Compose Material 3, Android Keystore AES-256-GCM (kein veraltetes `EncryptedSharedPreferences`). UI durchgehend auf Deutsch, keine Terminalbefehle in der App-Oberfläche.

## Verifikation
- Backend Lint & Tests: `./scripts/run-tests.sh`
- OpenAPI-Export: `backend/.venv/bin/python scripts/export_openapi.py`
- Release-APK: `./scripts/build-apk.sh`
- Backend-Deployment: `./scripts/deploy.sh`
