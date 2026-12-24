# Benutzeranleitung – Sonos Music Controller

Die App ist in fünf Hauptbereiche unterteilt (unten auf dem Smartphone, links als Navigationsleiste auf Tablets). Am unteren Rand bleibt der **Mini-Player** dauerhaft sichtbar; ein Tippen öffnet die vollständige Wiedergabeansicht.

## 1. Start
- Aktiven Lautsprecher wechseln oder Verbindung prüfen.
- Großes Albumcover, Titel, Interpret, Quelle, Play/Pause, Vor/Zurück, Lautstärkeregler und Stummschaltung.
- **Schnellstart-Kacheln:** Eigene angepinnte Favoriten mit einem Tipp starten.
- **Favoriten** & **Zuletzt abgespielt** für direkten Zugriff.

## 2. Suche (Amazon Music)
- **Amazon-Konto:** Statusanzeige mit Buttons zum Verbinden, Abschließen der Verknüpfung, Erneut verbinden oder Abmelden.
- **Kategorien:** Dynamisch aus Amazon SMAPI ermittelt (`Alle`, `Titel`, `Alben`, `Playlists`, `Interpreten`, `Podcasts`, `Episoden`).
- **Aktionen pro Treffer:** Direkt abspielen, als Nächstes abspielen, zur Warteschlange hinzufügen, als Favorit speichern oder Playlist/Album/Interpret öffnen.

## 3. Bibliothek & Favoriten
- **Sonos-Favoriten:** Alle auf dem Lautsprecher gespeicherten Favoriten (nicht direkt abspielbare Ordner wie `FV:2/6` sind entsprechend markiert).
- **Meine Favoriten:** Eigene Favoriten anlegen, bearbeiten, löschen und als Schnellstart-Kachel anpinnen.
- **Radio:** Eigene MP3-/AAC-Stream-URLs hinzufügen, vorab prüfen, abspielen oder vorhandene Sonos-TuneIn-Favoriten importieren.
- **Amazon-Bibliothek:** Persönliche Playlists, Alben, Interpreten und Titel direkt durchsuchen.
- **Lokal:** Musikdateien aus dem konfigurierten Lubuntu-Musikordner (Standard `~/Music`) durchsuchen und abspielen.

## 4. Warteschlange
- Aktuellen Titel hervorgehoben sehen und beliebige Titel direkt starten.
- Reihenfolge per Gedrückthalten & Ziehen (Drag-and-Drop) oder Pfeiltasten ändern.
- Einzelne Titel entfernen, Warteschlange leeren oder als Playlist speichern.

## 5. Lautsprecher & Einstellungen
- **Lautsprecher:** Automatische Suche (SSDP) oder manuelle IP-Eingabe, Raumname, IP, Modell, Firmware, Online-Status, Lautstärke.
- **Gruppen:** Lautsprechergruppen erstellen, Mitglieder entfernen/auflösen und Gruppenlautstärke regeln.
- **Klang:** Bass, Höhen, Balance und Loudness (nicht unterstützte Funktionen werden automatisch ausgeblendet/deaktiviert).
- **Einstellungen:** Backend-URL, API-Token, Verbindungstest, Design (Hell/Dunkel/System), dynamische Material-You-Farben und Amazon-Konto.

## Android-Systemintegration
- **Benachrichtigung & Sperrbildschirm:** Mediensteuerung über Media3 Remote-MediaSession.
- **Lautstärketasten:** Im Vordergrund steuern die physischen Tasten direkt den aktiven Sonos-Lautsprecher.
- **Widget & Quick-Settings-Kachel:** Schnelle Wiedergabesteuerung direkt vom Startbildschirm bzw. den Schnelleinstellungen.
- **App-Shortcuts:** Langes Drücken des App-Icons startet direkt gespeicherte Favoriten.
