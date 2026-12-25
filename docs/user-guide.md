# Benutzeranleitung – Sonos Music Controller

Die App läuft vollständig eigenständig auf deinem Smartphone – ohne PC-Server.

## 1. Start
- Aktiven Lautsprecher wechseln oder beim ersten Start direkt eine Sonos-Box per IP oder WLAN-Suche hinzufügen.
- Albumcover, Titel, Interpret, Quelle, Play/Pause, Vor/Zurück, Lautstärkeregler und Stummschaltung.
- **Haushalts-Schnellaktionen:** Alle Lautsprecher pausieren, Party-Modus starten oder alle Gruppen auflösen.
- **Szenen:** Eigene Szenen anlegen, bearbeiten, löschen und mit einem Tipp ausführen (optional auch als App-Shortcut oder NFC-Tag).
- **Eingangsquellen (Line-In):** Verfügbare Line-In-Eingänge direkt starten.
- **Schnellstart-Kacheln**, **Favoriten** und **Zuletzt abgespielt**.

## 2. Suche (Amazon Music)
- Amazon Music direkt in der App per Browser-AppLink verbinden, aktualisieren oder abmelden.
- Dynamisch ermittelte Suchkategorien (`Alle`, `Titel`, `Alben`, `Playlists`, `Interpreten`, `Podcasts`, `Episoden`).
- **Suchverlauf:** Zuletzt genutzte Suchbegriffe (bis zu 15 Einträge) werden lokal als Chips angezeigt und lassen sich erneut starten, einzeln entfernen oder komplett leeren.
- **Nachladen (Paging):** Bei größeren Trefferlisten und geöffneten Alben/Playlists lassen sich weitere Ergebnisse per „Mehr laden“ abrufen.
- Aktionen pro Treffer: Direkt abspielen, als Nächstes abspielen, zur Warteschlange hinzufügen, als Favorit speichern oder Playlist/Album/Interpret öffnen.

## 3. Bibliothek & Favoriten
- **Filterleiste:** Ein-/ausblendbarer Textfilter für die Listen in der Bibliothek.
- **Sonos-Favoriten:** Direkt vom Lautsprecher geladen (nicht direkt abspielbare Ordner sind entsprechend markiert).
- **Meine Favoriten:** Lokal auf dem Smartphone anlegen, bearbeiten, löschen und als Schnellstart-Kachel anpinnen.
- **Playlists (Sonos `SQ:` & lokal):** Im Lautsprecher gespeicherte Sonos-Playlists sowie lokal gesicherte Playlists anzeigen, durchsuchen (inkl. Nachladen), abspielen (auch im Zufallsmodus) oder nach Bestätigung löschen.
- **Radio & Radio Browser:** Eigene MP3-/AAC-Stream-URLs hinzufügen, vorab prüfen, abspielen oder Sonos-TuneIn-Favoriten importieren. Über **„Radiosender entdecken“** steht zusätzlich der Radio Browser (Suche, Top-Sender, Land/Tag, Vorhören und Speichern) bereit.
- **Amazon-Bibliothek:** Persönliche Playlists, Alben, Interpreten und Titel durchsuchen (inkl. Nachladen).
- **Musikbibliothek (optional):** Sofern eine lokale NAS-/Freigabe-Bibliothek (`A:`) im Sonos-System eingerichtet ist, erscheint ein eigener Tab zum Durchsuchen und Abspielen.

## 4. Warteschlange
- Aktuellen Titel sehen, Titel direkt starten, entfernen, per Drag-and-Drop oder Pfeilen sortieren, leeren oder als Sonos-Playlist speichern.
- **Filter & Nachladen (Paging):** Fortschrittsanzeige (`X von Y Titeln`), Button **„Weitere Titel laden“** sowie ein Textfilter (bei aktivem Filter sind Drag-and-Drop und Hoch/Runter vorübergehend deaktiviert).
- Sicheres Ersetzen: Vor dem Leeren prüft die App über Amazon SMAPI, ob der neue Eintrag auflösbar ist.

## 5. Player (Vollbild-Player)
- Schneller **Raumwechsel**, **Herz-Favorit** (speichert den aktuellen Titel direkt als Favorit) und direkter **Sprung zur Warteschlange**.
- **Sleep-Timer:** Feste Presets, **„Nach diesem Titel“** sowie eigene Dauer.
- **Sanft leiser:** Regelt die Lautstärke über `RampToVolume` stufenlos herunter.

## 6. Lautsprecher & Einstellungen
- **Sonos-Boxen konfigurieren:** Boxen per IP hinzufügen, bearbeiten, löschen, live testen oder per SSDP im WLAN suchen.
- **Gruppen & Schnellaktionen:** Lautsprechergruppen erstellen, Mitglieder lösen, Gruppenlautstärke/-mute steuern sowie „Alle pausieren“, Party-Modus und „Alle Gruppen auflösen“.
- **Wecker (`AlarmClock`):** Sonos-Wecker direkt anlegen, bearbeiten, aktivieren/deaktivieren und löschen (Uhrzeit, Wiederholung, Raum, Lautstärke, Dauer, Quelle).
- **Geräte-Einstellungen & Klang:** Bass, Höhen, Balance und Loudness sowie **Status-LED**, **Tastensperre** und ein lokales **Lautstärke-Limit (10–100 %)** pro Raum (nicht unterstützte Funktionen werden automatisch deaktiviert/ausgeblendet).
- **Eingangsquellen (Line-In):** Verfügbare Line-In-Eingänge anzeigen und direkt aktivieren.
- **Android-Extras & Datensicherung:**
  - **Anruf-Auto-Pause:** Pausiert die Sonos-Wiedergabe bei eingehenden oder aktiven Telefonaten und setzt sie auf Wunsch nach dem Auflegen wieder fort (benötigt die Laufzeitberechtigung `READ_PHONE_STATE`).
  - **NFC-Tags:** Beschreibt NFC-Tags mit Deep-Links (`sonoscontroller://open`) für Favoriten, Radiosender, Szenen oder „Alle pausieren“.
  - **JSON-Backup (SAF):** Exportiert und importiert Konfiguration, Boxen, Favoriten, Playlists, Radiosender, Szenen, Suchverlauf und Lautstärke-Limits (Zusammenführen oder Ersetzen). **Hinweis:** Amazon-Music-Tokens werden aus Sicherheitsgründen **nicht** im Backup gespeichert und müssen nach einem Import auf einem neuen Gerät ggf. neu verknüpft werden.
- **Design & Konto:** Hell/Dunkel/System, dynamische Material-You-Farben und Amazon-Music-Konto verwalten.

## Android-Systemintegration
- Benachrichtigungs- & Sperrbildschirmsteuerung über Media3 Remote-`MediaSessionService` (kein lokales Audio-Decoding, kein dauerhaftes Wakelock).
- Physische Lautstärketasten steuern im Vordergrund direkt den aktiven Sonos-Lautsprecher.
- **6 Homescreen-Widgets**, Quick-Settings-Kachel, dynamische App-Shortcuts (Favoriten & Szenen), NFC-Tag-Unterstützung und optionale Anruf-Auto-Pause.
