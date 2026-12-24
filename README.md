# MIXXXO

Eine Android-App, die [Mixxx](https://mixxx.org) per WLAN oder USB steuert
(Mixer, Effekte, Loops, Library). Sie sendet dieselben MIDI-Nachrichten wie ein
AKAI MIDImix mit dem **NEUNEUNEUNEU**-Mapping. Die Lichter kommen von Mixxx zurück.

**[APK herunterladen](../../releases/latest)** (Release → `MIXXXO.apk`, Android 6.0 oder neuer)

## Die drei Seiten

| Seite | Inhalt |
|---|---|
| **LIB** | Nur die **Playlists** von Mixxx. Tippen öffnet eine Playlist und zeigt ihre Titel; mit **< PLAYLISTS** geht es zurück. Suchen, LOAD und PLAY pro Deck, UP / DOWN / TAB / FOLDER. |
| **MIX** | Nur die große Fader-Ansicht: lange Fader (Volume, FX MIX), EQ / Gain / Filter, **Tempo mit + / − Buttons**, Loop, Beat-Größe, Nudge, NEXT / PLAY und die beweglichen Wellenformen beider Decks. Querformat und Hochformat sind getrennt gestaltet. |
| **FX** | Pro Deck alle Effekte (Claudinho REWIND / SPIRAL / VOX, FX WET / AMOUNT / SELECT) und alle Loops und Jumps (LOOP, LOOP IN, LOOP OUT, JUMP -/+, BEAT x2 und /2, PLAY), die Fader darunter. |

**Tempo:** Pro Deck gibt es `+1.0`, `+0.1`, eine Anzeige, `-0.1` und `-1.0` (Prozent, `+` = schneller). Ein Tipp auf die Anzeige setzt das Tempo auf 0.0 % zurück. Die Schritte sind auf 0,1 % genau, der Bereich ist ±9,5 %.

**LOOP** startet immer einen Loop in der gerade gewählten Beat-Größe (BEAT x2 / /2) und ersetzt dabei einen schon laufenden Loop. Noch einmal drücken, solange dieser Loop läuft, schaltet ihn aus. (Dafür muss das aktuelle Mapping `pc/controllers/NEUNEUNEUNEU.js` in Mixxx geladen sein.)

Das MIXXXO-Logo oben öffnet die Einstellungen (Bildschirmlage, Sortierung, AUTO DELAY).

## Einrichtung

**1. App:** `MIXXXO.apk` aus dem [Release](../../releases/latest) auf das Handy laden und
installieren (Installation aus unbekannten Quellen erlauben).

**2. PC (Linux, WLAN-Betrieb):** Das Verzeichnis `pc/` enthält die Gegenstelle.

    cd pc
    sh install.sh                # baut mixxxo-bridge (braucht gcc + alsa) und startet beide Dienste
    cp controllers/NEUNEUNEUNEU.* ~/.mixxx/controllers/

* `mixxxo-bridge` gibt Mixxx ein MIDI-Gerät **MIXXXO Wireless**. Das Handy findet den PC selbst.
* `mixxxo-library` liest die Mixxx-Datenbank (nur lesend) und liefert Playlists, Titel,
  Wellenformen und Cover (TCP 21929, UDP 21928 für MIDI).
* In Mixxx: Einstellungen → Controller → **MIXXXO Wireless** → Mapping **NEUNEUNEUNEU** laden → aktivieren.

Mit USB-Kabel geht es auch ohne Bridge: USB-Modus „MIDI“ am Handy wählen.

## Playlists und Mixxx

Mixxx lässt sich nicht fernsteuern, welche Playlist es anzeigt. Öffne dieselbe Playlist
in Mixxx wie in der App und tippe dann auf **SYNC**: Mixxx und App beginnen in der ersten
Zeile. Danach folgt die App jeder Bewegung der Auswahl.

## Selbst bauen

    sh tools/install-android-sdk.sh   # einmalig: Android-SDK
    sh build.sh                       # erzeugt MIXXXO.apk
    sh test/run.sh                    # Modelltest am PC

`build.sh` legt beim ersten Lauf einen eigenen Signaturschlüssel `mixxxo.keystore` an. Bewahre
ihn auf: Updates müssen mit demselben Schlüssel signiert sein. Er gehört nicht ins Repository.

Geschrieben mit Claude Code.
