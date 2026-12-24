# Architektur – Sonos Music Controller

## Gesamtarchitektur

```mermaid
flowchart LR
    A["Pixel 8 Pro (Android 18)\nCompose + Material 3 + Media3"] -- "HTTPS / WSS (Bearer Token)\nTailscale Serve :8448" --> B["Lubuntu FastAPI Backend\n127.0.0.1:8780 (systemd --user)"]
    A -. "Optional: LAN HTTP :8780" .-> B
    B -- "UPnP / SOAP :1400\nSSDP + soco.events" --> C["Sonos PLAY:1\n(192.168.1.50)"]
    B -- "SMAPI HTTPS (AppLink)\nFernet-verschlüsseltes Token" --> D["Amazon Music SMAPI"]
    B -- "SQLite (WAL)" --> E["Favoriten, Radio,\nVerlauf, Einstellungen"]
    B -- "HTTP Range (HMAC-signiert)" --> C
```

## Komponenten

### 1. FastAPI-Backend (`backend/app/`)
- **Asynchrones Ausführungsmodell:** Alle blockierenden SoCo-/UPnP- und SMAPI-Aufrufe laufen über `asyncio.to_thread` mit Timeouts (`10 s`) und Pro-Gerät-Locks.
- **Event-Architektur:** `EventHub` kombiniert echte UPnP-Subscriptions (`soco.events` auf Port `1400` in einem Daemon-Thread) mit adaptivem Polling-Fallback (`2 s` bei `PLAYING`, `10 s` bei `PAUSED`/`STOPPED`, `30 s` bei Unerreichbarkeit) und streamt Status-/Geräte-/Queue-Updates über `WS /api/v1/events`.
- **Amazon-Music-Integration (`amazon_service.py`):**
  - Verwendet ausschließlich die reguläre Sonos-SMAPI-AppLink-Autorisierung.
  - Token-Speicher (`EncryptedFileTokenStore`) verschlüsselt alle Token-Paare per Fernet (`0700`-Verzeichnis, `0600`-Dateien).
  - Wiedergabe nutzt stabile Objekt-IDs (`get_class(...).from_music_service(...)`) und prüft Auflösbarkeit vor `clear_queue()`.
- **Sicherheit (`security.py`, `logging_config.py`):**
  - Konstantzeitsichere API-Token-Prüfung (`hmac.compare_digest`), Fail-Closed (503) ohne konfiguriertes Token.
  - Strukturierte JSON-Logs mit Regex-Redaktion für Tokens, Keys, `sig=`, Passwörter und `linkCode`.
  - SSRF-geschützter Artwork-Proxy (Allowlist für bekannte Sonos-LAN-IPs `:1400/getaa*` und öffentliche HTTPS-Bildhosts mit DNS-IP-Prüfung).
  - HMAC-SHA256-signierte URLs für lokale Audiodateien, sodass der Sonos-Lautsprecher kein Master-API-Token benötigt.
- **Persistenz (`db.py`):** SQLite im WAL-Modus (`~/.config/sonos-music-controller/state.db`) für manuelle Geräte, eigene Favoriten, Radiosender, Verlauf, Einstellungen und gespeicherte Playlists.

### 2. Native Android-App (`android/`)
- **Architektur:** Single-Activity Compose-App mit MVVM, `StateFlow`, Kotlin Coroutines und Repository-Schicht.
- **Netzwerk:** Dynamischer Base-URL- und Bearer-Auth-Interceptor (Retrofit 2 + Kotlinx Serialization + OkHttp 4 WebSocket + authentifiziertes Coil `ImageLoader`), sodass Backend-Adresse und Token ohne Neustart umgestellt werden können.
- **Lokale Sicherheit:** Android Keystore AES-256-GCM (`SecureCredentialStore`) ohne veraltetes `EncryptedSharedPreferences`.
- **Systemintegration:** `MediaSessionService` mit leichtgewichtigem Remote-`SimpleBasePlayer` (`PLAYBACK_TYPE_REMOTE`), kein lokales Audio-Streaming, kein dauerhaftes Wakelock. Zusätzlich Startbildschirm-Widget, Quick-Settings-Kachel, dynamische App-Shortcuts und physische Lautstärketasten.

## Bewertung einer serverlosen Android-App (Chaquopy / natives UPnP)

| Aspekt | Backend auf Lubuntu (gewählt) | Chaquopy (SoCo in Android) | Reines Kotlin UPnP/SMAPI |
| --- | --- | --- | --- |
| Amazon AppLink + Token-Sicherheit | Sehr stabil, 24/7 verfügbar, Fernet `0600` | Machbar, aber `+15–30 MB` APK, Python-Packaging & Background-Einschränkungen auf Android 18 | Hoher Eigenaufwand für SMAPI/SOAP/DIDL-Edgecases |
| UPnP-Events im Hintergrund | Zuverlässig auf Linux (`:1400`), kein Akkuverbrauch | Eingeschränkt durch Android Doze/Background-Limits | Eingeschränkt durch Android Doze/Multicast-Locks |
| Fernsteuerung via Tailscale | Funktioniert auch außerhalb des WLANs | Nur im Heim-LAN | Nur im Heim-LAN |
| Lokale Musikbibliothek | Direkt von Lubuntu streamen | Nicht sinnvoll | Nicht sinnvoll |
| Abhängigkeits- & Wartungsaufwand | Klein, standardkonform, gut testbar | Hoch (Python + Android-ABIs + SoCo-Patches) | Hoch |

**Fazit:** Die gewählte Architektur (Lubuntu-Backend via `systemd` + Tailscale Serve HTTPS + native Android-App) ist wartungsarm, akkuschonend, sicher und auch außerhalb des Heim-WLANs nutzbar. Eine rein serverlose Kotlin-Variante ohne Backend ist als langfristige Erweiterung für reinen Heim-LAN-Betrieb denkbar, sobald Android-seitiges Multicast/UPnP und AppLink-SOAP nachgebaut würden.
