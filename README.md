# Sonos Music Controller

Eigenständige, **100 % serverlose native Android-App** (Kotlin, Jetpack Compose, Material 3, Media3) zur unabhängigen Steuerung von Sonos-Lautsprechern **ohne PC-Backend** und **ohne offizielle Sonos-App** – inklusive direkter Amazon-Music-Integration (SMAPI/AppLink).

## Highlights

- **Kein PC / kein Server nötig:** Die App spricht direkt im lokalen WLAN über HTTP/UPnP/SOAP (`Port 1400`) mit deinen Sonos-Boxen und direkt per HTTPS/SOAP mit Amazon Music SMAPI (`https://sonos.smapi.amazonmusic.com/`).
- **Sonos-Boxen einfach per IP konfigurieren:** Füge eine Sonos-IP hinzu (optional mit eigenem Raumnamen); weitere Lautsprecher und Gruppen desselben Haushalts werden automatisch über `ZoneGroupTopology` erkannt. Zusätzlich steht eine optionale WLAN-Suche (SSDP) bereit.
- **Sichere Speicherung:** Amazon-Music-Tokens und ausstehende AppLink-Daten werden direkt auf dem Smartphone per **Android Keystore (AES-256-GCM)** verschlüsselt gespeichert.
- **Moderne Benutzeroberfläche (Deutsch):** Material 3, Hell-/Dunkel-/System-Modus, dynamische Farben, responsive Smartphone- & Tablet-Layouts, dauerhafter Mini-Player + Vollbild-Player (inkl. Raumwechsel, Herz-Favorit, Queue-Sprung, erweitertem Sleep-Timer und „Sanft leiser“).
- **Playlists, Wecker, Szenen & Audio-Quellen:** Sonos-Playlists (`SQ:`) & lokale Playlists, Sonos-Wecker (`AlarmClock`), frei definierbare Szenen, Hardware-Einstellungen (LED, Tastensperre, Lautstärke-Limit), Radio Browser, optionale lokale NAS-Musikbibliothek (`A:`) sowie Line-In (`AudioIn`).
- **Android-Systemintegration & Extras:** Media3 Remote-`MediaSessionService` (Benachrichtigung & Sperrbildschirm ohne lokales Audio-Decoding), **6 Homescreen-Widgets**, Quick-Settings-Kachel, dynamische Favoriten-/Szenen-App-Shortcuts, physische Lautstärketasten, **NFC-Tags** (`sonoscontroller://open`), **Anruf-Auto-Pause** (`READ_PHONE_STATE`) und **JSON-Backup** (strikt ohne Amazon-Tokens).

## Verzeichnisstruktur

```text
sonos-music-controller/
├── android/          # Eigenständige Kotlin/Compose Android-App (Direktbetrieb)
├── scripts/          # Build- & Test-Skripte
├── docs/             # Architektur, Installation, Nutzung, Troubleshooting, Machbarkeit
├── README.md
└── AGENTS.md
```

## Dokumentation

- [Architektur (serverloses Direktprotokoll)](docs/architecture.md)
- [Installations- & Einrichtungsanleitung](docs/installation.md)
- [Benutzeranleitung](docs/user-guide.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Unterstützte Funktionen & bekannte Einschränkungen](docs/capabilities-and-limitations.md)
- [Machbarkeits- & Live-Verifikationsbericht](docs/phase1-feasibility.md)

## Tests & Build

```bash
./scripts/run-tests.sh   # Android JVM-Unit-Tests (offline, MockWebServer)
./scripts/build-apk.sh   # Lokaler Release-Build (oder direkt im Android-APK-Build-Portal)
```
