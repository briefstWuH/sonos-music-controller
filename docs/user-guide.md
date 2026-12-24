# Benutzeranleitung – Sonos Music Controller

Die App läuft vollständig eigenständig auf deinem Smartphone – ohne PC-Server.

## 1. Start
- Aktiven Lautsprecher wechseln oder beim ersten Start direkt eine Sonos-Box per IP oder WLAN-Suche hinzufügen.
- Albumcover, Titel, Interpret, Quelle, Play/Pause, Vor/Zurück, Lautstärkeregler und Stummschaltung.
- **Schnellstart-Kacheln**, **Favoriten** und **Zuletzt abgespielt**.

## 2. Suche (Amazon Music)
- Amazon Music direkt in der App per Browser-AppLink verbinden, aktualisieren oder abmelden.
- Dynamisch ermittelte Suchkategorien (`Alle`, `Titel`, `Alben`, `Playlists`, `Interpreten`, `Podcasts`, `Episoden`).
- Aktionen pro Treffer: Direkt abspielen, als Nächstes abspielen, zur Warteschlange hinzufügen, als Favorit speichern oder Playlist/Album/Interpret öffnen.

## 3. Bibliothek & Favoriten
- **Sonos-Favoriten:** Direkt vom Lautsprecher geladen (nicht direkt abspielbare Ordner sind entsprechend markiert).
- **Meine Favoriten:** Lokal auf dem Smartphone anlegen, bearbeiten, löschen und als Schnellstart-Kachel anpinnen.
- **Radio:** Eigene MP3-/AAC-Stream-URLs hinzufügen, vorab prüfen, abspielen oder Sonos-TuneIn-Favoriten importieren.
- **Amazon-Bibliothek:** Persönliche Playlists, Alben, Interpreten und Titel durchsuchen.

## 4. Warteschlange
- Aktuellen Titel sehen, Titel direkt starten, entfernen, per Drag-and-Drop oder Pfeilen sortieren, leeren oder als Sonos-Playlist speichern.
- Sicheres Ersetzen: Vor dem Leeren prüft die App über Amazon SMAPI, ob der neue Eintrag auflösbar ist.

## 5. Lautsprecher & Einstellungen
- **Sonos-Boxen konfigurieren:** Boxen per IP hinzufügen, bearbeiten, löschen, live testen oder per SSDP im WLAN suchen.
- **Gruppen:** Lautsprechergruppen erstellen, Mitglieder lösen und Gruppenlautstärke/-mute steuern.
- **Klang:** Bass, Höhen, Balance und Loudness (nicht unterstützte Funktionen werden automatisch deaktiviert/ausgeblendet).
- **Design & Konto:** Hell/Dunkel/System, dynamische Material-You-Farben und Amazon-Music-Konto verwalten.

## Android-Systemintegration
- Benachrichtigungs- & Sperrbildschirmsteuerung über Media3 Remote-`MediaSessionService` (kein lokales Audio-Decoding, kein dauerhaftes Wakelock).
- Physische Lautstärketasten steuern im Vordergrund direkt den aktiven Sonos-Lautsprecher.
- Startbildschirm-Widget, Quick-Settings-Kachel und dynamische App-Shortcuts für Favoriten.
