# Sonos Music Controller

Eigenständige, native Android-App (Kotlin, Jetpack Compose, Material 3, Media3) und abgesichertes FastAPI-/SoCo-Backend zur unabhängigen Steuerung von Sonos-Lautsprechern mit regulärer Amazon-Music-Integration (AppLink/SMAPI).

## Überblick

- **Backend (Lubuntu):** Python 3.13, FastAPI, SoCo `0.33.2`, REST-API (`/api/v1/*`), WebSocket (`/api/v1/events`) mit UPnP-Subscriptions + adaptivem Polling-Fallback, SQLite (WAL), Fernet-verschlüsselter Token-Speicher, lokaler Medien-Endpunkt mit HMAC-Signatur, automatisch gestartet via `systemd --user`.
- **Android-App (Pixel 8 Pro / Android 18):** Kotlin, Jetpack Compose, Material 3 (Dark/Light/System + Dynamic Colors), MVVM + StateFlow, Retrofit + OkHttp WebSocket, Coil, Android Keystore (AES-256-GCM), Media3 `MediaSessionService` (Remote-Steuerung ohne lokales Audio-Decoding), Startbildschirm-Widget, Quick-Settings-Kachel, App-Shortcuts, physische Lautstärketasten.
- **Sicherheit:** Bearer/API-Key-Authentifizierung (konstantzeitsicher), Tailscale-Serve-HTTPS (nur Tailnet), keine Zugangsdaten/Tokens im Git oder in Logs, SSRF-geschützter Cover-Proxy, HMAC-signierte lokale Medien-URLs.

## Verzeichnisstruktur

```text
sonos-music-controller/
├── android/          # Native Kotlin/Compose Android-App
├── backend/          # FastAPI + SoCo 0.33.2 Backend
├── tests/            # Automatisierte Backend-Unit-, Security- & Contract-Tests
├── scripts/          # Build-, Test-, Deploy- & Verifikationsskripte
├── deployment/       # systemd-Unit, config.env.example, artifacts/
├── docs/             # Architektur, API-Vertrag, OpenAPI, Anleitungen, Phase-1-Bericht
├── README.md
└── AGENTS.md
```

## Dokumentation

- [Architektur & Bewertung serverloser Alternativen (Chaquopy)](docs/architecture.md)
- [API-Dokumentation](docs/api.md) & [OpenAPI-Schema](docs/openapi.json) & [API-Vertrag](docs/api-contract.md)
- [Phase-1-Machbarkeitsbericht](docs/phase1-feasibility.md)
- [Installationsanleitung (Lubuntu & Pixel 8 Pro)](docs/installation.md)
- [Benutzeranleitung](docs/user-guide.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Unterstützte Funktionen & bekannte Einschränkungen](docs/capabilities-and-limitations.md)

## Schnellbefehle

```bash
./scripts/run-tests.sh   # Ruff, Pytest, Android Unit-Tests
./scripts/build-apk.sh   # Signierte Release-APK bauen & prüfen
./scripts/deploy.sh      # Backend-Service via systemd installieren/neustarten
```
