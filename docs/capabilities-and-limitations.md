# Unterstützte Funktionen & bekannte Einschränkungen

Dieser Bericht unterscheidet strikt zwischen **tatsächlich live auf Hardware getesteten**, **automatisiert getesteten / implementierten** und **technisch eingeschränkten** Funktionen.

## 1. Live auf Sonos PLAY:1 & Lubuntu-Backend verifiziert

- Automatische SSDP-Erkennung und manuelle Verbindung zum Sonos PLAY:1 (S2, Firmware `86.12-83150`)
- Auslesen von Modell, Firmware, Raumname, IP, Online-Status, Gruppe, Lautstärke, Stummschaltung, Bass, Höhen, Loudness, Balance, Crossfade, Play-Mode, Sleep-Timer
- Balance-Schreiben (`(LF, RF)`-Kanalsteuerung) und Zurücksetzen
- UPnP-Event-Subscriptions (`soco.events` auf Port `1400`) für `avTransport` und `renderingControl`
- Reguläre Amazon-Music-AppLink-Autorisierung und verschlüsselte Fernet-Speicherung (`0600`) inkl. Wiederverwendung in neuen Prozessen und nach `systemd`-Neustart
- Dynamische Ermittlung der Amazon-Music-SMAPI-Suchkategorien (`all`, `tracks`, `albums`, `playlists`, `podcasts`, `episodes`, `artists`)
- Amazon-Music-Suche (`playlists`, `tracks`, `albums`, `artists`) & Root-Browse (`Library`, `User Playlists`)
- **Live-Wiedergabe einer Amazon-Music-Playlist**, eines **Einzeltracks** und eines **Albums** über stabile Objekt-IDs (`s.add_to_queue()` → `s.play_from_queue(0)`)
- Wiedergabesteuerung auf aktiver Amazon-Playlist (`Play`, `Pause`, `Stop`, `Next`)
- Sonos-Favoriten auslesen, nicht abspielbare Ordner (`FV:2/6`) erkennen (`playable: false`), TuneIn-Favorit live abspielen
- Internetradio / Direkt-MP3-Stream live abspielen (`PLAYING`) & stoppen (`STOPPED`), ungültiges Schema (`file://`) ablehnen
- WebSocket `WS /api/v1/events` mit Live-`status_update`-Zustellung
- API-Authentifizierung (`401` ohne Token, `200` mit Bearer-Token), Log-Redaktion für WebSocket-`?token=`-Parameter (`NO_TOKEN_LEAK_IN_LOGS`)
- `systemd --user`-Autostart (`enabled`, `active`, `Linger=yes`) und Tailscale-Serve-HTTPS (nur Tailnet, kein Funnel)

## 2. Implementiert & durch automatisierte Tests (Mocks) abgedeckt

- Vollständige REST-API (50 HTTP-Pfade + OpenAPI 3.1 in `docs/openapi.json`)
- Sichere Warteschlangen-Ersetzung (Validierung vor `clear_queue()`), Drag-and-Drop-Reorder (`ReorderTracksInQueue`), Speichern als Sonos-Playlist mit SQLite-Fallback
- Gruppenverwaltung (Erstellen, Beitreten, Verlassen, Gruppenlautstärke, Gruppen-Mute)
- Eigene Favoriten (CRUD, Schnellstart-Kacheln), Verlauf (`recent_plays`), Radio-Verwaltung inkl. Redirect-SSRF-Prüfung & TuneIn-Import
- Lokale Musikbibliothek (`mutagen`-Scanner für `.mp3`, `.flac`, `.m4a`, `.ogg`, `.wav`, Cover-Extraktion, HMAC-signierter HTTP-Range-Stream)
- SSRF-sicherer Cover-Proxy (`/api/v1/artwork`) und geschützter APK-Download (`/downloads/sonos-music-controller.apk` mit `X-APK-SHA256`)
- Sliding-Window-Rate-Limiter gegen unkontrollierte Wiederholungsversuche

## 3. Android-App & Build-Portal

- Die native Android-App (Kotlin, Jetpack Compose, Material 3, MVVM, Keystore AES-256-GCM, Media3 Remote `MediaSessionService`, Widget, Quick-Settings-Kachel, App-Shortcuts, physische Lautstärketasten) wird über Gradle / Android APK Build-Portal kompiliert und signiert.
- **Hinweis zu echten Gerätetests:** Build, Signaturprüfung (`apksigner`) und JVM-Unit-Tests laufen automatisiert auf Lubuntu; die interaktive Bedienung auf dem Google Pixel 8 Pro (Android 18 Beta 1) inklusive Sperrbildschirm-/Widget-/Shortcut-Verhalten muss nach der Installation manuell auf dem Gerät gegengeprüft werden.

## 4. Bekannte technische Einschränkungen

1. **Einzelner Lautsprecher im Testnetz:** Multi-Room-Gruppierung (`join`/`unjoin`, Gruppenlautstärke) ist implementiert und per Mock getestet, konnte mangels zweitem physischen Sonos-Lautsprecher jedoch nicht live mit Hardware getestet werden.
2. **Spotify-Container-Favoriten:** Spotify-Favoriten werden erkannt und korrekt als Container klassifiziert; die tatsächliche Wiedergabe erfordert einen im Sonos-System aktiv autorisierten Spotify-Account (im Gegensatz zu Amazon Music nicht über SMAPI-AppLink in dieser App authentifiziert).
3. **Live-Radio-Metadaten / Seeking:** Internetradio-Streams liefern teils keine Albumcover/Titelinfos und unterstützen kein Vorspulen (`can_seek: false`).
4. **Amazon-Music-Funktionsumfang:** Der Zugriff erfolgt ausschließlich über die von Amazon für Sonos freigegebene SMAPI-Schnittstelle. Nicht von SMAPI bereitgestellte Funktionen (z. B. DRM-geschützte Downloads, Offline-Speicherung oder direkte Stream-Nachbildung) werden bewusst nicht unterstützt.
5. **Android-18-Hintergrundbeschränkungen:** Die Remote-`MediaSession` spiegelt den Status ohne eigenes Audio-Decoding und ohne dauerhaftes Wakelock; im tiefen Doze-Modus kann die Statusaktualisierung außerhalb der App verzögert erfolgen.
6. **Abhängigkeit vom Backend:** Die Steuerung erfordert ein erreichbares Lubuntu-Backend (über Tailscale-HTTPS oder Heim-WLAN); siehe [Architektur](architecture.md) zur Bewertung einer rein serverlosen Chaquopy-/Kotlin-Alternative.
