# Unterstützte Funktionen & bekannte Einschränkungen

Dieser Bericht trennt klar zwischen **live auf echter Hardware getesteten**, **automatisiert per Unit-Test/MockWebServer geprüften** und **bewusst eingeschränkten** Funktionen.

## 1. Live auf Sonos PLAY:1 verifiziert (reiner Kotlin-Direktclient)

- `SonosSoapClient` direkt gegen Sonos PLAY:1 (`S2`, Firmware `86.12-83150`, Port `1400`):
  - `fetchDeviceDescription` (Modell, Firmware, Raumname, UID)
  - `GetZoneGroupState` (Haushalts- & Gruppenerkennung)
  - `getDeviceStatus` (Wiedergabestatus, Titel/Interpret/Album/Cover, Zeit, Lautstärke, Mute, Modi)
  - `getSoundSettings` (Bass, Höhen, Loudness, Balance-Erkennung)
  - `getFavorites` (Sonos-Favoriten inkl. Klassifizierung)
  - `getQueue` (Warteschlange)
- `AmazonSmapiClient` direkt gegen `https://sonos.smapi.amazonmusic.com/` (ohne PC-Backend):
  - Dynamische Suchkategorien aus `ManifestUri` / `presentationMap.xml` (`all`, `tracks`, `albums`, `playlists`, `podcasts`, `episodes`, `artists`) inkl. `id -> mappedId`-Auflösung
  - Live-Playlist-Suche (`"Weihnachten"` → 18 echte Playlists)
  - Live-Root-Browse (`Library`, `User Playlists`)
  - **Live-Wiedergabe einer Amazon-Music-Playlist** über SoCo-0.33.2-DIDL-Lite (`AddURIToQueue` → `SetAVTransportURI` → `Seek` → `Play` → `PLAYING` → `Pause` → `Stop`, Lautstärke wiederhergestellt)

## 2. Automatisiert getestet (offline JVM-Unit-Tests & MockWebServer)

- **32/32 Offline-Tests bestanden** (plus 1 opt-in Live-Test, der ohne `SONOS_LIVE_IP` sauber übersprungen wird):
  - `SonosXmlUtilsTest` (7): XML-Escaping, RFC-3986-Encoding, DIDL-Lite-Builder/Parser, `ZoneGroupState` (inkl. `Invisible="1"`), Favoriten-Klassifizierung, `ReorderTracksInQueue`-Mathematik
  - `SonosSoapClientTest` (4): Gerätebeschreibung, Status/EQ-Fallback, Warteschlange, Favoriten, Wiedergabe/Lautstärke/Balance
  - `AmazonSmapiClientTest` (5): AppLink Begin/Complete, SOAP-Header, `TokenRefreshRequired`-Auto-Refresh + Retry, `AuthTokenExpired`/HTTP 401 → `AMAZON_AUTH_REQUIRED`, dynamische `presentationMap`-Kategorien, `verifyResolvable`
  - `UrlUtilsTest` (5), `FormattersTest` (5), `ApiErrorMappingTest` (3), `SonosModelsJsonTest` (3)

## 3. Noch nicht live auf Zielhardware geprüft

- Interaktive Bedienung, Media3-Benachrichtigung/Sperrbildschirm, Startbildschirm-Widget, Quick-Settings-Kachel, App-Shortcuts und physische Lautstärketasten auf dem **Google Pixel 8 Pro (Android 18 Beta 1)**
- Amazon-Music-AppLink-Anmeldung über Chrome Custom Tab direkt auf dem Smartphone (das SMAPI-Protokoll selbst wurde per MockWebServer und live gegen Amazon getestet)
- Multi-Room-Gruppierung (`join`/`unjoin`, Gruppenlautstärke) – nur ein physischer Sonos-Lautsprecher im Testnetz
- Spotify-Container-Favoriten (erfordert aktives Spotify-Konto im Sonos-System)

## 4. Bewusste Einschränkungen (serverloser Betrieb)

- Steuerung direkt im Heim-WLAN (für Zugriff von unterwegs ist ein VPN/Tailscale Subnet Router erforderlich).
- Kein Streaming lokaler Musikdateien von einem PC.
- Eigene App-Favoriten, konfigurierte IPs und gespeicherte Radiosender liegen lokal auf dem Smartphone.
- Amazon-Music-Funktionen beschränken sich strikt auf die offizielle Sonos-SMAPI-Schnittstelle (kein DRM-Bypass, keine Offline-Downloads).
