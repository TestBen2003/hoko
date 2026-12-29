# Hoko Kalender

Kalender-App für Android (ab Android 12) mit Widget für den Startbildschirm.
Ohne Konto, ohne Werbung; alle Termine liegen auf dem Handy.

- **Widget:** Monat mit Terminen, darunter die nächsten Termine. `+` öffnet die Schnelleingabe, ein Tag das Tagesblatt. Dazu ein zweites Widget nur mit der Liste.
- **Schnelleingabe:** `Zahnarzt morgen 14:30`, `Kino Fr 20 Uhr @Cinemaxx`, `Urlaub 12.7. bis 26.7.`, `jeden Montag 19-21 Uhr Training`
- **Kalender-Links abonnieren** (`https://`, `webcal://`, Google-Freigabelinks), automatische Aktualisierung alle 1–24 Stunden
- **ICS-Dateien** importieren und eigene Kalender als ICS sichern
- **Feiertage** für alle Bundesländer, Österreich und die Schweiz (überregional), offline berechnet
- Monat, Woche, Tag, Liste, Suche, Serientermine, Erinnerungen, mehrere Kalender mit Farben

## Hoko Musik (`musik/`)

Eigene kleine App: Spotify-Widget in einer Zeile (4×1, größer ziehbar) mit Cover, Wiedergabegerät,
Fortschritt, Zufall, Zurück, Play/Pause, Vor und Wiederholen. Die Farbe kommt aus dem Cover oder ist
fest (Blaugrau, Grau, Schwarz). Ohne Spotify-Anmeldung und ohne Internetrecht: Die Steuerung läuft
über die Mediensitzung von Android, wofür der Benachrichtigungszugriff nötig ist. In den
Fortschrittsbalken kann man tippen, aber nicht ziehen – das erlauben Android-Widgets nicht.

## Aufbau

| Ordner (`app/src/main/java/de/hoko/kalender`) | Inhalt |
|---|---|
| `core` | ICS lesen/schreiben, Serien, Feiertage, Texterkennung – reines Kotlin ohne Android |
| `data` | Speicherung (eine ICS-Datei pro Kalender) und Aktualisierung der Abos |
| `notify` | Erinnerungen |
| `widget` | Startbildschirm-Widgets |
| `ui` | Oberfläche (Jetpack Compose) |

## Bauen

```
./gradlew testDebugUnitTest     # Tests; Bilder der Oberfläche landen in app/build/screenshots
./gradlew connectedDebugAndroidTest # Kern-Tests auf angeschlossenem Handy oder Emulator
HOKO_KEYSTORE=/pfad/hoko-schluessel.jks HOKO_KEYSTORE_PASSWORD=… ./gradlew assembleRelease
```

Der Signaturschlüssel gehört **nicht** ins Repo. Ein Update lässt sich nur dann über die
installierte App installieren, wenn es mit demselben Schlüssel signiert ist. Vor jedem Update
`versionCode` in `app/build.gradle.kts` bzw. `musik/build.gradle.kts` erhöhen.
