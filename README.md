# Onyx

Ein ruhiger Android-Launcher mit klarem Glas und den echten App-Logos als feine Linien.

<img src="docs/nacht.png" width="260" alt="Startbildschirm mit Hintergrund Nacht"> <img src="docs/abendrot.png" width="260" alt="Startbildschirm mit Hintergrund Abendrot">

## Installieren

1. Lade die neueste `onyx-….apk` unter [Releases](../../releases/latest) auf dein Handy.
2. Öffne die Datei und erlaube deinem Browser einmal, Apps zu installieren.
3. Starte Onyx und tippe auf „Als Standard festlegen“.

Onyx braucht Android 12 oder neuer. Updates holst du später in den Onyx-Einstellungen: Onyx-Icon antippen, dann „Nach Updates suchen“.

## Bedienung

- **Nach oben wischen:** alle Apps, Suche, Rechner, Einstellungen, Websuche
- **Nach unten wischen:** Benachrichtigungen
- **Freie Stelle halten:** Apps und Widgets hinzufügen, Hintergrund, Einstellungen
- **App halten:** Menü. Weiterziehen verschiebt sie, auf einer anderen App entsteht ein Ordner

## Datenschutz

Keine Werbung, kein Konto, keine Statistik. Ins Internet geht Onyx nur in zwei Fällen: für das Wetter-Widget (der Ort, den du selbst wählst, geht an [Open-Meteo](https://open-meteo.com)) und wenn du auf „Nach Updates suchen“ tippst (Abfrage bei GitHub). Das Musik-Widget braucht Zugriff auf Benachrichtigungen, weil Android den laufenden Titel sonst nicht verrät. Die Benachrichtigungen selbst liest Onyx nicht.

## Selbst bauen

`./gradlew assembleRelease` (Android SDK 37, JDK 17 oder neuer). Ohne eigenen Schlüssel wird mit dem Debug-Schlüssel signiert.

## Fremde Bestandteile

Symbole von [Phosphor Icons](https://phosphoricons.com) (MIT), Schrift [Inter](https://rsms.me/inter) (SIL OFL 1.1), Wetterdaten von Open-Meteo.com (CC BY 4.0). Lizenztexte liegen in `licenses/`. App-Logos und Marken gehören ihren Inhabern.
