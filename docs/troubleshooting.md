# Troubleshooting

## App kann Backend nicht erreichen
- Prüfe auf Lubuntu: `systemctl --user status sonos-music-controller.service`
- Prüfe Health-Endpunkt: `curl -sS http://127.0.0.1:8780/api/v1/health`
- Bei Tailscale-URL: Prüfe, ob Tailscale auf dem Pixel 8 Pro aktiv ist und `tailscale serve status` den Port `8448` zeigt.
- Bei LAN-URL (`http://<lan-ip>:8780`): Prüfe, ob Smartphone und Server im selben WLAN sind und keine Firewall Port `8780` blockiert.

## HTTP 401 „Nicht autorisiert“
- Stelle sicher, dass das in der App eingegebene API-Token exakt `SONOS_API_TOKEN` in `~/.config/sonos-music-controller/config.env` entspricht (ohne Leerzeichen/Zeilenumbrüche).

## Amazon Music meldet „Anmeldung erforderlich“ (HTTP 401 / `AMAZON_AUTH_REQUIRED`)
- Öffne in der App **Suche** → **Mit Amazon verbinden**, melde dich regulär im Browser an, bestätige die Verknüpfung und tippe anschließend auf **Verknüpfung abschließen**.
- Das neue Token wird automatisch verschlüsselt in `~/.config/sonos-music-controller/amazon_tokens.enc` gespeichert und bleibt nach Neustarts erhalten.

## Sonos PLAY:1 wird nicht automatisch gefunden
- Nutze **Lautsprecher** → **IP manuell hinzufügen** (z. B. `192.168.1.50`).
- Prüfe Erreichbarkeit: `curl -sS --max-time 4 http://<sonos-ip>:1400/xml/device_description.xml`.

## Radio-Stream spielt nicht ab
- Nutze die Stream-Prüfung in **Bibliothek** → **Radio**. Manche Streams verwenden HTTP-Redirects auf inkompatible Playlists oder blockieren Sonos User-Agents. Die Warteschlange wird bei fehlerhaften URLs nicht überschrieben.

## Coverbilder werden nicht geladen
- Der Artwork-Proxy (`/api/v1/artwork`) erlaubt aus Sicherheitsgründen nur bekannte Sonos-LAN-IPs (`:1400/getaa*`) und freigegebene HTTPS-Bildhosts (`SONOS_ALLOWED_ARTWORK_HOSTS`). Bei neuen legitimen Radio-Logo-Hosts kann die Hostliste in `config.env` ergänzt werden.

## Logs prüfen (auf Lubuntu)
```bash
journalctl --user -u sonos-music-controller.service -n 100 --no-pager
```
Tokens, Passwörter, `linkCode` und HMAC-Signaturen werden automatisch durch den Log-Redaktionsfilter geschwärzt.
