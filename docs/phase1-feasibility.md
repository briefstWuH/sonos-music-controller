# Machbarkeits- & Live-Verifikationsbericht

## Ergebnis: 100 % serverloser Direktbetrieb verifiziert

Ursprünglich wurde in Phase 1 die Sonos-/Amazon-Music-Kommunikation über `soco==0.33.2` (Python) verifiziert, um die genauen Protokoll-Details zu ermitteln. Anschließend wurde die komplette Steuerung **nativ in Kotlin** umgesetzt (kein PC-Backend, kein Python/Chaquopy) und **live gegen einen Sonos PLAY:1 (`S2`, Firmware `86.12-83150`) sowie Amazon Music SMAPI verifiziert**.

*(Konkrete Heimnetz-IPs, Geräte-UIDs und persönliche Favoritennamen sind für das öffentliche Repository anonymisiert.)*

## Verifizierte Protokolldetails (SoCo 0.33.2 → Kotlin)

1. **Sonos UPnP/SOAP (`Port 1400`):**
   - `GET /xml/device_description.xml` liefert `roomName`, `modelName`, `softwareVersion`, `displayVersion`, `UDN`.
   - `ZoneGroupTopology:GetZoneGroupState` erkennt automatisch weitere Lautsprecher & Gruppen desselben Haushalts (`Invisible="1"`-Geräte werden übersprungen).
   - `AVTransport`, `RenderingControl` (inkl. Balance `(LF, RF)`), `GroupRenderingControl`, `ContentDirectory` (`Q:0` Warteschlange, `FV:2` Favoriten), `DeviceProperties`, `SystemProperties` (`R_TrialZPSerial`), `MusicServices` (`ListAvailableServices`) funktionieren direkt ohne Proxy.
2. **Amazon Music SMAPI (`https://sonos.smapi.amazonmusic.com/`):**
   - `service_id=201`, `service_type=51463`, `auth_type=AppLink`.
   - `ManifestUri` → `presentationMap.uri` liefert die dynamischen Suchkategorien (`all`, `tracks`, `albums`, `playlists`, `podcasts`, `episodes`, `artists`) inklusive der für `search()` nötigen `id -> mappedId`-Zuordnung.
   - `complete_authentication` erfordert `link_device_id.ifBlank { deviceId }`.
   - `albumArtURI` kann XML-Attribute (z. B. `requiresAuthentication="false"`) tragen – der DOM-Parser liest zuverlässig den Textknoten aus.
   - `soco://...` (Tracks) bzw. `x-rincon-cpcontainer:...` (Playlists/Alben) mit `id="0fffffff<percent-encoded>"` und `desc="SA_RINCON51463_"` spielt Amazon-Music-Playlists, -Alben und -Tracks direkt auf Sonos S2 ab.
3. **Live-Ergebnis des Kotlin-Clients (`LiveSonosDirectIntegrationTest`):**
   - `LIVE_CATS=[all, tracks, albums, playlists, podcasts, episodes, artists]`
   - `LIVE_PLAYLISTS`: 18 Treffer für `"Weihnachten"` (u. a. *Deutsche Weihnachtslieder*, *Weihnachts-Hits*, *Rock-Weihnachten*)
   - `LIVE_ROOT=[Library, User Playlists]`
   - Playlist-Wiedergabe live gestartet (`PLAYING`), pausiert, gestoppt und Ausgangslautstärke wiederhergestellt.
