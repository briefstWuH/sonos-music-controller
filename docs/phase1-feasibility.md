# Phase 1 – Machbarkeitsanalyse & Live-Verifikation

Stand: Live verifiziert auf Lubuntu (Ubuntu 26.04.1 LTS, Python 3.13.18, `soco==0.33.2`) gegen einen **Sonos PLAY:1** im lokalen Netzwerk. *(Konkrete Heimnetz-IPs, Geräte-UIDs und persönliche Favoritennamen sind für das öffentliche Repository anonymisiert.)*

## 1. Verifizierte Infrastruktur & Token-Persistenz

- **Python Virtual Environment:** `backend/.venv` (Python 3.13.18 via `uv`, reproduzierbar in `backend/requirements.txt` und `backend/requirements.lock`)
- **Verschlüsselter Token-Speicher:** `backend/app/services/token_store.py` (`EncryptedFileTokenStore`, Fernet, Verzeichnis `0700`, `token.key` und `amazon_tokens.enc` jeweils `0600`)
- **Unit-Tests (`tests/test_token_store.py`):** **4/4 bestanden**
- **Amazon-AppLink-Autorisierung:** Erfolgreich abgeschlossen; Token-Paar verschlüsselt unter `~/.config/sonos-music-controller/amazon_tokens.enc` gespeichert und **in einem neuen Python-Prozess** erfolgreich wiederverwendet (`has_token_fresh_process: true`).

## 2. Live-Probe Sonos PLAY:1

- **SSDP-Erkennung (`soco.discover(timeout=5)`):** Funktioniert direkt auf dem LAN-Interface.
- **Gerätedaten:** Modell `Sonos Play:1` (`S1`), Firmware `86.12-83150`, Display `27.5`, Hardware `1.8.3.7-2.0`, S2, Coordinator `true`.
- **Steuerung & Klang (live geprüft):**
  - `volume`, `mute`, `bass`, `treble`, `loudness`, `cross_fade`, `play_mode`, `sleep_timer` lesbar.
  - `balance`: Lesen (`[100, 100]`) **und** Setzen (`(90, 100)` → `[90, 100]` → wiederhergestellt `[100, 100]`) erfolgreich (`effective: true`).
- **UPnP-Events (`soco.events`):** Funktioniert direkt mit der Stdlib auf Port `1400` (`avTransport` und `renderingControl` liefern sofort Initial-Events mit allen Statusvariablen).

## 3. Verifizierte Amazon-Music-Integration (SMAPI + Live-Wiedergabe)

- **Service-Metadaten:** `service_id=201`, `service_type=51463`, `auth_type=AppLink`, `secure_uri=https://sonos.smapi.amazonmusic.com/`
- **Dynamisch ermittelte Suchkategorien (`available_search_categories`):** `all`, `tracks`, `albums`, `playlists`, `podcasts`, `episodes`, `artists`
- **Root-Browse (`get_metadata("root")`):**
  - `library` (`Library`): `library:playlists`, `library:playlists:followed`, `library:artists`, `library:albums`, `library:tracks`, `library:podcasts` (7 Einträge)
  - `playlists` (`User Playlists`): Persönliche Playlists des Nutzers (UUID-basierte IDs)
- **Live-Suche nach `"Weihnachten"`:**
  - `playlists`: 18 Treffer mit stabilen ASIN-/Playlist-IDs & `album_art_uri`
  - `tracks`: 10 Treffer (Limit 10), inkl. `artist`, `album_art_uri`, `id`
  - `albums`: 10 Treffer (Limit 10), inkl. `artist`, `album_art_uri`, `id`
  - `artists`: 10 Treffer (Limit 10), inkl. `album_art_uri`, `id`
- **Live-Wiedergabe auf Sonos PLAY:1 (Lautstärke 12, anschließend gestoppt & Ausgangslautstärke wiederhergestellt):**
  - **Playlist (*Deutsche Weihnachtslieder*, `catalog:playlist:asin:B01M8Q0IC9`):** Strategie `A_direct_add_to_queue` (`s.add_to_queue(playlist)` → `s.play_from_queue(0)`) funktionierte **auf Anhieb** → `PLAYING` (*Fröhliche Weihnacht überall*, Helene Fischer, `0:02:29`, echtes Cover).
  - **Transportsteuerung auf aktiver Amazon-Playlist:** `pause()` → `PAUSED_PLAYBACK`, `play()` → `PLAYING`, `next()` → `PLAYING` (*Morgen Kinder wird`s was geben*, `next_advanced: true`).
  - **Einzeltrack (`catalog:track:asin:B0HNKM3C74`):** `s.add_to_queue(track)` → `PLAYING` (`0:02:32`).
  - **Album (`catalog:album:asin:B01M4FWIIV`):** `s.add_to_queue(album)` → `PLAYING` (*Stille Nacht*, `0:04:24`).
  - **Zusätzliche Metadaten:** `get_media_metadata(track.id)` liefert `artistId`, `albumId`, `duration`, `trackNumber`, `canPlay`, `canSkip`, `canSeek`, `canAddToFavorites`. `get_media_uri(track.id)` liefert eine HTTPS-Stream-URL (vom Sonos-Gerät selbst genutzt; wird im Backend nicht nachgebildet/gecacht).

## 4. Verifizierte Sonos-Favoriten & Direkt-MP3

| Typ | Beispiel-ID | Ergebnis |
| --- | --- | --- |
| Spotify-Container (`x-rincon-cpcontainer`, `sid=2`) | `FV:2/3` | Gelistet (Container) |
| TuneIn-Streams (`x-sonosapi-stream`, `sid=303`) | `FV:2/4` u. a. | Live getestet: `PLAYING` via `play_uri(uri, meta)` |
| Leerer Container (`resources: []`) | `FV:2/6` | Als `playable: false` erkannt |

- **Direkt-MP3 (`https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3`):** Live getestet → `PLAYING` (`0:06:12`) → `stop()` → `STOPPED`.

## 5. SoCo-0.33.2-Erkenntnisse für die Backend-Implementierung

1. `album_art_uri` bei SMAPI-Browse-Containern kann ein Dict (`{"@requiresAuthentication": "false", "#text": "https://...svg"}`) statt eines Strings sein – wird im Backend normalisiert.
2. Unauthentifizierte SMAPI-Aufrufe können `requests.HTTPError` (HTTP 401) statt `MusicServiceAuthException` werfen – beide werden auf HTTP 401 (`AMAZON_AUTH_REQUIRED`) abgebildet.
3. `complete_authentication(link_code=..., link_device_id=...)` unterstützt nahtlos prozessübergreifenden AppLink-Abschluss.
4. `s.add_to_queue(item)` funktioniert für Amazon-Music-Playlists, -Alben und -Tracks trotz `MusicService.desc == "SA_RINCON51463_"` und `sn=0` zuverlässig direkt gegen die Sonos S2 Firmware `86.12-83150`; der Lautsprecher löst die Streams intern auf `x-sonosapi-hls-static:...sid=201&flags=40&sn=3` auf.
5. `s.music_services` / `/status/accounts` liefert auf S2 ein leeres `<ZPSupportInfo></ZPSupportInfo>`; für den direkten Queue-Pfad über `s.add_to_queue()` ist die `sn`-Auflösung jedoch nicht erforderlich.
