# API-Dokumentation

Das vollständige maschinenlesbare OpenAPI-3.1-Schema liegt unter [openapi.json](openapi.json) und ist im laufenden Backend unter `/docs` (Swagger UI) bzw. `/openapi.json` erreichbar.

Die vollständige Übersicht aller Endpunkte, DTO-Modelle, Fehlercodes und WebSocket-Nachrichten findest du in [api-contract.md](api-contract.md).

## Authentifizierung

- `GET /api/v1/health` ist öffentlich (ohne sensible Daten).
- Alle weiteren `/api/v1/*`-Endpunkte und `/downloads/sonos-music-controller.apk` erwarten ein gültiges `SONOS_API_TOKEN` über:
  - `Authorization: Bearer <TOKEN>`
  - `X-API-Key: <TOKEN>`
  - `?token=<TOKEN>` (für WebSocket `/api/v1/events`, Artwork-Proxy und direkten Browser-Download)
- Lokale Streams (`GET /api/v1/local-media/stream/{track_id}?exp=...&sig=...`) nutzen zeitlich begrenzte HMAC-SHA256-Signaturen.

## Kurzübersicht Endpunktgruppen

| Gruppe | Pfadpräfix | Zweck |
| --- | --- | --- |
| Health | `/api/v1/health` | Status, SoCo-Version, Amazon-Auth-Status, UPnP-Events |
| Geräte & Gruppen | `/api/v1/devices`, `/api/v1/groups` | SSDP-Erkennung, manuelle IP, Status, Klang (EQ/Balance), Gruppen |
| Wiedergabe | `/api/v1/devices/{device_id}/*` | Play, Pause, Stop, Next, Prev, Seek, Volume, Mute, Mode, Sleep-Timer |
| Warteschlange | `/api/v1/devices/{device_id}/queue*` | Anzeigen, Hinzufügen, Abspielen, Sortieren, Löschen, Speichern |
| Amazon Auth | `/api/v1/auth/amazon/*` | AppLink Status, Begin, Complete, Logout |
| Musikdienste | `/api/v1/music/*` | Dienste, Suche (dynamische Kategorien), Browse, Wiedergabe per ID |
| Favoriten & Verlauf | `/api/v1/favorites*`, `/api/v1/recent` | Sonos- & eigene Favoriten, Abspielen, Verlauf |
| Internetradio | `/api/v1/radio*` | Sender verwalten, Stream-Validierung, Abspielen, TuneIn-Import |
| Lokale Medien | `/api/v1/local-media*` | Scannen, Durchsuchen, Cover, HMAC-Stream mit HTTP Range |
| Proxy & APK | `/api/v1/artwork`, `/downloads/sonos-music-controller.apk` | SSRF-sicherer Cover-Proxy, geschützter APK-Download |
| Live-Events | `WS /api/v1/events` | `status_update`, `devices_update`, `queue_update`, `ping` |
