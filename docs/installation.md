# Installations- & Einrichtungsanleitung

Für diese App wird **kein PC-Backend** und **kein API-Token** benötigt.

## 1. APK bauen / beziehen

- **Android APK Build-Portal (empfohlen):** Repository als Projekt mit `--subdir android` einbinden (`assembleRelease` + automatisches Versions-Hochzählen + dauerhafte Signatur).
- **Lokal bauen:** `./scripts/build-apk.sh` (benötigt Android SDK + OpenJDK 17/21).

## 2. Auf dem Smartphone installieren

1. Lade die signierte APK herunter (z. B. über das Build-Portal).
2. Tippe auf die APK und erlaube bei Bedarf **„Aus dieser Quelle installieren“**.
3. Öffne **Sonos Musik**.

## 3. Sonos-Boxen konfigurieren

1. Auf der Startseite (oder unter **Lautsprecher** → **Sonos-Boxen konfigurieren**):
   - Tippe auf **Box per IP hinzufügen**.
   - Gib die IP-Adresse deiner Sonos-Box im Heim-WLAN ein (z. B. `192.168.1.50`) und optional einen eigenen Anzeigenamen.
   - Die App prüft die Box sofort live und liest Raumname, Modell und Firmware aus.
   - *Tipp:* Bereits eine konfigurierte Box reicht aus, damit weitere Sonos-Boxen und Gruppen desselben Haushalts automatisch erkannt werden.
2. Alternativ kannst du **Im WLAN suchen (SSDP)** nutzen.

## 4. Amazon Music verbinden (optional, direkt in der App)

1. Öffne **Suche** → **Mit Amazon verbinden** (oder unter **Lautsprecher** → **Amazon Music**).
2. Melde dich regulär im Browser-Tab bei Amazon an und bestätige die Verknüpfung.
3. Tippe in der App auf **Verknüpfung abschließen**.
4. Die Zugangsdaten werden verschlüsselt im **Android Keystore (AES-256-GCM)** gespeichert und beim App-Neustart automatisch wiederverwendet.
