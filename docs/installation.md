# Installationsanleitung

## 1. Backend auf Lubuntu

1. Repository klonen / öffnen: `~/repos/sonos-music-controller`
2. Python 3.13 Virtual Environment erstellen und Abhängigkeiten installieren:
   ```bash
   uv venv --python 3.13 backend/.venv
   uv pip install --python backend/.venv/bin/python -r backend/requirements.lock
   ```
3. Konfiguration unter `~/.config/sonos-music-controller/config.env` (`chmod 0600`) anlegen – Vorlage siehe `deployment/config.env.example` (`SONOS_API_TOKEN`, `SONOS_DEFAULT_SPEAKER_IP`, `SONOS_LAN_HOST`).
4. Dienst installieren, aktivieren und starten:
   ```bash
   ./scripts/deploy.sh
   ```
   Voraussetzung für automatischen Start ohne interaktive Anmeldung ist `Linger=yes` (`loginctl show-user "$USER" -p Linger`).
5. Optional Tailscale Serve HTTPS (nur im eigenen Tailnet, kein Funnel):
   ```bash
   tailscale serve --bg --https=8448 http://127.0.0.1:8780
   ```

## 2. Erreichbare Adressen (Platzhalter)

- **HTTPS (Tailscale, empfohlen auf Android):** `https://<dein-host>.ts.net:8448`
- **LAN HTTP (nur Heimnetz):** `http://<lan-ip>:8780`
- **API-Token anzeigen (nur lokal auf dem Server):**
  ```bash
  grep '^SONOS_API_TOKEN=' ~/.config/sonos-music-controller/config.env
  ```

## 3. APK bauen & auf Android installieren

### Variante A – Android APK Build-Portal (empfohlen)
Dieses Repository enthält ein vollständiges Gradle-Projekt unter `android/` (mit `gradlew` und literalen `versionCode`/`versionName`-Werten) und ist direkt für das lokale Android-APK-Build-Portal (`--subdir android`) kompatibel. Das Portal klont das Git-Repo, baut `assembleRelease` mit RAM-Limits und signiert die APK dauerhaft mit dem Portal-Keystore.

### Variante B – Geschützter direkter Download vom Backend
Öffne im Browser auf dem Smartphone (Tailnet aktiv oder im Heim-WLAN):
- `https://<dein-host>.ts.net:8448/downloads/sonos-music-controller.apk?token=<SONOS_API_TOKEN>`
- oder `http://<lan-ip>:8780/downloads/sonos-music-controller.apk?token=<SONOS_API_TOKEN>`

### Variante C – Per USB/ADB
```bash
adb install -r deployment/artifacts/sonos-music-controller.apk
```

## 4. Ersteinrichtung in der App

1. Öffne **Sonos Music Controller**.
2. Wechsle in **Lautsprecher** → **Einstellungen**.
3. Trage deine **Backend-Adresse** ein (`https://<dein-host>.ts.net:8448` oder `http://<lan-ip>:8780`).
4. Füge das **API-Token** aus `~/.config/sonos-music-controller/config.env` ein (wird per Android Keystore AES-256-GCM verschlüsselt gespeichert).
5. Tippe auf **Verbindung testen** und wähle oben deinen Sonos-Lautsprecher aus.
6. Bei erster Nutzung von Amazon Music tippe unter **Suche** auf **Mit Amazon verbinden**, melde dich regulär im Browser an und bestätige anschließend mit **Verknüpfung abschließen**.
