# Troubleshooting

## Sonos-Box nicht erreichbar
- Stelle sicher, dass Smartphone und Sonos-Box im selben Heim-WLAN sind (kein Gast-WLAN mit Client-Isolation).
- Prüfe die IP-Adresse in deinem Router oder in der Lautsprecher-Konfiguration und bearbeite den Eintrag unter **Lautsprecher** → **Bearbeiten**.
- Wenn **Im WLAN suchen (SSDP)** keine Box findet (Multicast-Filter im Router/Mesh), füge einfach **eine** bekannte Sonos-IP manuell hinzu – weitere Boxen im selben Haushalt werden automatisch über `GetZoneGroupState` geladen.

## Amazon Music meldet „Anmeldung erforderlich“
- Öffne **Suche** → **Mit Amazon verbinden**, bestätige die Verknüpfung im Browser und tippe auf **Verknüpfung abschließen**.
- Das neue Token wird automatisch im Android Keystore (AES-256-GCM) gespeichert. Abgelaufene Kurzzeit-Tokens erneuert die App bei `TokenRefreshRequired` selbstständig im Hintergrund.

## Radio-Stream startet nicht
- Nutze die Stream-Prüfung in **Bibliothek** → **Radio**. Manche Streams verwenden weitergeleitete Playlists oder blockieren bestimmte Clients. Bei ungültigen URLs wird die aktuelle Warteschlange nicht gelöscht.

## Coverbilder fehlen
- Prüfe die WLAN-Verbindung zur Sonos-Box (relative `/getaa`-Pfade werden direkt von `http://<sonos-ip>:1400` geladen) bzw. zum Internet für Amazon-Music-Cover.
- Manche Live-Radiostreams senden keine Coverbilder oder Titelinfos.
