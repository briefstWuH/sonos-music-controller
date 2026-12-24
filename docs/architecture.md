# Architektur – Serverloser Direktbetrieb (Android)

## Gesamtarchitektur

```mermaid
flowchart LR
    A["Android-App (Kotlin / Compose / Media3)\nAndroid Keystore AES-256-GCM"] -- "HTTP / UPnP SOAP :1400\n(direkt im Heim-WLAN)" --> B["Sonos-Lautsprecher\n(per IP konfiguriert oder SSDP)"]
    A -- "HTTPS / SMAPI SOAP\n(AppLink-Token im Keystore)" --> C["Amazon Music SMAPI\nsonos.smapi.amazonmusic.com"]
    A -- "HTTP / HTTPS" --> D["Albumcover & Radio-Streams\n(Stream-Prüfung)"]
    A -- "SharedPreferences + JSON" --> E["Boxen-Konfiguration, Favoriten,\nRadiosender, Verlauf"]
```

## Warum kein PC-Backend und kein Chaquopy?

Die App wurde als **reine Kotlin-Implementierung** ohne externen Server und ohne eingebettetes Python (Chaquopy) umgesetzt:
- **Keine zusätzliche Laufzeit / kein PC:** Die APK bleibt kompakt (~13 MB), ohne Python-Runtime oder `lxml`-Native-Builds.
- **Direkte Steuerung im WLAN:** Alle Sonos-Befehle (`AVTransport`, `RenderingControl`, `GroupRenderingControl`, `ContentDirectory`, `ZoneGroupTopology`, `DeviceProperties`, `SystemProperties`, `MusicServices`) sind direkte HTTP-SOAP-Aufrufe an Port `1400`.
- **Automatische Haushaltserkennung:** Bereits eine einzige konfigurierte Sonos-IP genügt, um über `ZoneGroupTopology:GetZoneGroupState` weitere Lautsprecher und Gruppen desselben Haushalts zu erkennen (`Invisible="1"`-Sub/Surround-Satelliten werden gefiltert).
- **Direktes Amazon Music SMAPI:** AppLink-OAuth (`getAppLink` / `getDeviceAuthToken`), `TokenRefreshRequired`-Auto-Refresh, dynamisches `presentationMap`-Mapping (`id -> mappedId`), Suche, Library-Browse und Wiedergabe laufen direkt per HTTPS/SOAP; Tokens liegen ausschließlich AES-256-GCM-verschlüsselt im **Android Keystore**.
- **Akkuschonend:** Statt eines dauerhaften UPnP-Callback-Servers im Hintergrund nutzt die App Vordergrund-adaptives Polling (`1,5 s` während `PLAYING`, `5 s` im Leerlauf, pausiert im Hintergrund) plus sofortigem Refresh nach jeder Benutzeraktion.
- **Kompatibilität mit Sonos S2:** Das DIDL-Lite-Format für Amazon-Music-Elemente (`0fffffff...`, `soco://...` für Tracks, `x-rincon-cpcontainer:...` für Playlists/Alben, `SA_RINCON51463_`) entspricht exakt dem gegen Sonos S2 (`86.12-83150`) live verifizierten Format.

## Bewusste Trade-offs ohne PC-Backend

- Steuerung direkt im Heim-WLAN (oder von unterwegs per Tailscale Subnet Router).
- Kein Streaming lokaler Musikdateien von einem PC-Ordner.
- Kein zentraler Mehrgeräte-Sync für eigene App-Favoriten/Radiosender (Sonos-Favoriten, Warteschlange und Amazon-Bibliothek liegen ohnehin auf Sonos bzw. bei Amazon).
