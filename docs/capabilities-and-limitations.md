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

Die Offline-Suite umfasst neben den bestehenden Basis-Tests die Testklassen für alle vier Erweiterungsphasen (die exakte Gesamtzahl wird abschließend durch den `verifier`-Lauf ermittelt; der opt-in Live-Test wird ohne `SONOS_LIVE_IP` sauber übersprungen):

- **Basis-Testklassen:**
  - `SonosXmlUtilsTest`: XML-Escaping, RFC-3986-Encoding, DIDL-Lite-Builder/Parser, `ZoneGroupState` (inkl. `Invisible="1"`), Favoriten-Klassifizierung, `ReorderTracksInQueue`-Mathematik
  - `SonosSoapClientTest`: Gerätebeschreibung, Status/EQ-Fallback, Warteschlange, Favoriten, Wiedergabe/Lautstärke/Balance
  - `AmazonSmapiClientTest`: AppLink Begin/Complete, SOAP-Header, `TokenRefreshRequired`-Auto-Refresh + Retry, `AuthTokenExpired`/HTTP 401 → `AMAZON_AUTH_REQUIRED`, dynamische `presentationMap`-Kategorien, `verifyResolvable`
  - `UrlUtilsTest`, `FormattersTest`, `ApiErrorMappingTest`, `SonosModelsJsonTest`
- **Phasen 1–4 (`Phase1And2FeaturesTest`, `Phase3And4FeaturesTest` sowie Erweiterungen in `SonosXmlUtilsTest` & `SonosSoapClientTest`):**
  - **Phase 1:** Sonos-Playlists (`SQ:`) & lokale Playlists, Suchverlauf (max. 15 Einträge), Haushalts-Schnellaktionen, Herz-Favorit (`buildFavoriteFromStatus`), Sleep-Timer „Nach diesem Titel“, Filter & Paging für Suche/Bibliothek/Warteschlange
  - **Phase 2:** Sonos-Wecker (`AlarmClock` XML-Parsing & CRUD), `DeviceProperties` (LED/Tastensperre), `RampToVolume`, lokales Lautstärke-Limit (`10–100 %`), Szenen-Speicher & -Ausführung
  - **Phase 3:** `RadioBrowserClient` (Mirror-Fallback, `url_resolved`-Priorität, Stream-URL-Filter per MockWebServer), lokale NAS-Musikbibliothek (`A:` Browse/Erkennung), Line-In (`AudioIn`)
  - **Phase 4:** `AppBackupManager` (JSON-Export/-Import, Merge/Replace, strikt ohne Amazon-Tokens, Validierung), `NfcSonosHelper` (URI-Build/Parse), `CallPauseStateMachine` (Anruf-Statusübergänge)

## 3. Noch nicht live auf Zielhardware geprüft

- Interaktive Bedienung, Media3-Benachrichtigung/Sperrbildschirm, **6 Homescreen-Widgets**, Quick-Settings-Kachel, App-Shortcuts und physische Lautstärketasten auf dem **Google Pixel 8 Pro (Android 18 Beta 1)**
- Amazon-Music-AppLink-Anmeldung über Chrome Custom Tab direkt auf dem Smartphone (das SMAPI-Protokoll selbst wurde per MockWebServer und live gegen Amazon getestet)
- Multi-Room-Gruppierung (`join`/`unjoin`, Gruppenlautstärke, Party-Modus) – nur ein physischer Sonos-Lautsprecher im Testnetz
- Spotify-Container-Favoriten (erfordert aktives Spotify-Konto im Sonos-System)
- **Neue Funktionen der Phasen 1–4 (bisher nur offline per Unit-Test/MockWebServer verifiziert):**
  - Sonos-Wecker (`AlarmClock`)
  - `DeviceProperties` (Status-LED & Tastensperre)
  - `RampToVolume` („Sanft leiser“)
  - Lokale NAS-Musikbibliothek (`A:`)
  - Line-In (`AudioIn`)
  - Radio Browser Live-API
  - NFC-Tag-Schreiben/-Lesen auf physischen Tags
  - JSON-Backup Export/Import via Storage Access Framework (SAF)
  - Anruf-Auto-Pause (`READ_PHONE_STATE`)

## 4. Bewusste Einschränkungen (serverloser Betrieb)

- Steuerung direkt im Heim-WLAN (für Zugriff von unterwegs ist ein VPN/Tailscale Subnet Router erforderlich).
- Kein Streaming lokaler Musikdateien von einem PC.
- Eigene App-Favoriten, konfigurierte IPs und gespeicherte Radiosender liegen lokal auf dem Smartphone.
- Amazon-Music-Funktionen beschränken sich strikt auf die offizielle Sonos-SMAPI-Schnittstelle (kein DRM-Bypass, keine Offline-Downloads).
