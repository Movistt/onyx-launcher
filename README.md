# Onyx

Ein ruhiger, dunkler Android-Launcher mit Glas-Uhr und den echten App-Logos in Silber.

<img src="docs/start.png" width="260" alt="Startbildschirm mit Glas-Uhr"> <img src="docs/suche.png" width="260" alt="App-Menü mit Bereichen">

## Installieren

1. Lade die neueste `onyx-….apk` unter [Releases](../../releases/latest) auf dein Handy.
2. Öffne die Datei und erlaube deinem Browser einmal, Apps zu installieren.
3. Starte Onyx und tippe auf „Als Standard festlegen“.

Onyx braucht Android 12 oder neuer. Updates holst du später in den Onyx-Einstellungen: Onyx-Icon antippen, dann „Nach Updates suchen“.

## Bedienung

- **Nach oben wischen:** App-Menü mit Bereichen, Suche, Rechner, Einstellungen, Websuche. Die Suche verzeiht Tippfehler, kennt Abkürzungen („yt“) und Begriffe („Musik“) und merkt sich auf dem Handy, was du öffnest. Runterwischen schließt es wieder
- **Würfel im App-Menü:** öffnen und auf das Plus tippen, um Apps einzufügen. Oder eine App halten und „Würfel wechseln“ wählen. Ganz unten legst du eigene Würfel an und änderst die Reihenfolge
- **Glas-Uhr halten:** „Uhr anpassen“ ändert Größe, Höhe und Glasstärke
- **Nach unten wischen:** Benachrichtigungen
- **Freie Stelle oder Widget halten:** Apps und Widgets hinzufügen, Hintergrund, Einstellungen
- **App halten:** Menü. Das Plus neben einer App-Funktion legt sie als Widget auf den Start. Weiterziehen verschiebt sie, auf einer anderen App entsteht ein Ordner

## Datenschutz

Keine Werbung, kein Konto, keine Statistik. Ins Internet geht Onyx nur in zwei Fällen: für das Wetter-Widget (der Ort, den du selbst wählst, geht an [Open-Meteo](https://open-meteo.com)) und wenn du auf „Nach Updates suchen“ tippst (Abfrage bei GitHub). Das Musik-Widget braucht Zugriff auf Benachrichtigungen, weil Android den laufenden Titel sonst nicht verrät. Die Benachrichtigungen selbst liest Onyx nicht. Die Termine auf dem Startbildschirm liest Onyx nur, wenn du den Kalender erlaubst. Sie bleiben auf dem Handy.

## Selbst bauen

`./gradlew assembleRelease` (Android SDK 37, JDK 17 oder neuer). Ohne eigenen Schlüssel wird mit dem Debug-Schlüssel signiert.

## Fremde Bestandteile

Symbole von [Phosphor Icons](https://phosphoricons.com) (MIT), Logoformen von [Simple Icons](https://simpleicons.org) (CC0), Schrift [Inter](https://rsms.me/inter) (SIL OFL 1.1), Wetterdaten von Open-Meteo.com (CC BY 4.0). Lizenztexte liegen in `licenses/`. App-Logos und Marken gehören ihren Inhabern.
