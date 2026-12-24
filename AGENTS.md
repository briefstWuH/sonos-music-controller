# AGENTS.md – Entwicklerhinweise für KI-Agenten

## Architektur
- **100 % serverlose native Android-App** unter `android/` (Package `de.sonosmusiccontroller.app`, `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, Kotlin 2.1, Jetpack Compose Material 3, OkHttp 4, Media3).
- Kein PC-Backend, kein Python/Chaquopy, kein Retrofit, keine API-Tokens.
- Direkte Protokollschicht unter `android/app/src/main/java/de/sonosmusiccontroller/app/data/direct/`:
  - `SonosXmlUtils.kt` (XXE-sichere XML-Helfer, RFC-3986-Encoding, SoCo-0.33.2-DIDL-Lite-Builder)
  - `SonosSoapClient.kt` (UPnP/SOAP direkt an `http://<ip>:1400`)
  - `SsdpDiscovery.kt` (UDP-Multicast mit `MulticastLock`)
  - `AmazonSmapiClient.kt` (HTTPS/SOAP direkt an Amazon Music SMAPI inkl. AppLink, `TokenRefreshRequired`-Retry und dynamischem `presentationMap`-Mapping `id -> mappedId`)
  - `DirectLocalStore.kt` (konfigurierte Sonos-Boxen, Favoriten, Radio, Verlauf)
  - `DirectPollingManager.kt` (Vordergrund-adaptives Polling: `1,5 s` playing, `5 s` idle)

## Regeln
- **Keine Geheimnisse committen:** Niemals `.env`, `*.key`, `*.enc`, `*.jks`, `local.properties`, reale Heimnetz-IPs, Geräte-UIDs oder Tokens in Git aufnehmen.
- UI durchgehend auf **Deutsch**; keine Terminalbefehle in der App-Oberfläche.
- `android/app/build.gradle.kts` behält literale `versionCode`-/`versionName`-Werte und `signingConfig = null` ohne lokale Keystore-Env, damit das Android-APK-Build-Portal sauber auto-bumpt und signiert.
- RAM-schonende Gradle-Flags in `android/gradle.properties` beibehalten (`daemon=false`, `parallel=false`, `workers.max=2`, `-Xmx2048m`).

## Verifikation
- Offline-Unit-Tests: `./scripts/run-tests.sh`
- Opt-in Live-Hardwaretest (wird ohne `SONOS_LIVE_IP` sauber übersprungen):
  `SONOS_LIVE_IP=<ip> ./gradlew --no-daemon testDebugUnitTest --tests de.sonosmusiccontroller.app.LiveSonosDirectIntegrationTest`
