# ADR 0004: Mapsforge + OpenAndroMaps zusätzlich zu MapLibre

- Status: angenommen
- Datum: 2026-12-08
- Entscheidung: Mapsforge 0.25.0 als zweiter Kartenmotor für OpenAndroMaps-Karten (`.map`), MapLibre bleibt für PMTiles;
  den Motor wählt die App nach der Kartenart. Umfang (Besitzer, 08.12.2026): voller
  Gleichstand (funktional; Flüssigkeit darf abweichen und ist hier gemessen).
- Umgesetzt in: PRs #39–#43 (gestapelt, Teil 1–5)

> **Kurz**
> - **Was gilt:** OpenAndroMaps-Karten (z. B. Deutschland in drei Teilen) laufen mit allen Funktionen wie die
>   PMTiles-Karten: Standort, Folgen, Drehen, Kompass, Tracks, Punkte, Planer, Ziel, Tippen, Track als Bild.
> - **Was anders ist:** Mapsforge zoomt in ganzen Stufen und gleitet mit eigener Kamerafahrt; die Karte baut beim
>   Wechsel der Kartenart den Bildschirm kurz neu auf (Zustand bleibt).
> - **Risiko:** Mapsforge erscheint seit 0.26 nicht mehr auf Maven Central (dort zuletzt 0.25.0, April 2025). Neuere
>   Fassungen (zuletzt 0.31.0, Oktober 2026) gibt es nur zum Selbstbauen. Für die App reicht 0.25.0; ein Update
>   wäre eigene Arbeit (unten „Wartung“).
> - **Offen:** nichts zu entscheiden; Handtests HT11 ff. auf dem Pixel (Kompass, Drehgeste, Flüssigkeit).

Begriffe: *Kartenmotor* = Bibliothek, die die Karte zeichnet (MapLibre: Grafikkarte, Vektorkacheln; Mapsforge:
Prozessor, Kacheln als Bilder); *Kaltstart* = App-Start, bis die Linien der gespeicherten Tracks auf der Karte stehen.

## Kontext
ADR 0001 wählte MapLibre mit PMTiles. Für Wanderkarten fehlen dort Wanderwege und Höhenlinien (ADR 0002). OpenAndroMaps
liefert fertige Offline-Wanderkarten für Mapsforge (Deutschland ≈ 6,7 GB in drei Teilen, Stil Elevate).
Der Besitzer wollte sie testen und dann Mapsforge zusätzlich in der App haben.

## Entscheidung
- Fachliche Schnittstelle `MapEngine` (`map/MapEngine.kt`): Karte, Ebenen, Standort, Kamera, Tippen, Kartenbild.
  Kartenbibliotheken nur unter `map/maplibre/` bzw. `map/mapsforge/` (Test `MapEnginePurityTest`).
- Alle `.map`-Teile zusammen = eine Karte „OpenAndroMaps“ (`MultiMapDataStore`, Policy DEDUPLICATE: an der Teilgrenze
  gemessen, RETURN_ALL verliert doppelte Namen).
- Wechsel der Kartenart = Neuaufbau der Activity mit übergebener Kamera und Folgen-Zustand.
- Eigene Ebenen, Treffer-Test und Standort-Kamera für Mapsforge selbst gebaut (drehfeste reine Funktionen mit Tests);
  Track-Bild offscreen Kachel für Kachel (`MapsforgeSnapshot`, Lage per `TileFrame`).

## Gleichstand der Funktionen
| Funktion | MapLibre (PMTiles) | Mapsforge (OpenAndroMaps) | Beleg |
|---|---|---|---|
| Karte, Kartenwechsel, Quellenangabe | ja | ja, Stil Elevate (Wandern) oder eingebaut | G3 |
| Tracks, Punkte, Planer, Ziel | ja | ja | O2, O3 |
| Tippen, langes Tippen | ja | ja (auch gedreht) | O2 |
| Standort mit Genauigkeit, Folgen, Drehen nach Kurs/Kompass | ja | ja | L2, L3 |
| Track als Bild | ja | ja, Quellenangabe „… · OpenAndroMaps“ | E2 |

## Messung (Container Redroid, Teil 5)
Redroid (Android 14, Software-Grafik, 1080 × 2424, 420 dpi) auf einem ARM-Server, Deutschland-Teile North/Mid/South mit
Elevate (Wandern), Mengentest-Bestand (11 Tracks, 100 373 Trackpunkte, 4012 Punkte). Werkzeuge `tools/container/`
(`startup.py`, `engines.py`, `frames.py`, `image_check.py`), End-APK sha256 8127e257… (Kopf 304023e). Grenzen
ohne Vorprobe gesetzt. MapLibre-Heap mit der APK davor (gleicher MapLibre-Code).

| Messung | OpenAndroMaps (Mapsforge) | PMTiles (MapLibre) | Grenze |
|---|---|---|---|
| Kaltstart bis Tracklinien (Median aus 3) | 2,07 s (Faktor 0,83) | 2,49 s | OAM ≤ 2,0 × MapLibre ± 20 % |
| Kachel rendern z12 / z14 / z16 (Median aus 25, 704 px) | 317 / 45 / 25 ms (p95 bis 0,5 s bei z12) | — (Vektorkacheln, GPU) | — |
| Bildzeit beim Schwenken, 2 min (Median / p95) | 8 / 25 ms (eigene Ebenen 3 / 7 ms) | — | — |
| Heap (Java + Native) nach 2 min Schwenken | 241 MB (Java 43 + Native 198) | 316 MB (Java 15 + Native 301) | OAM ≤ 256 MB |
| 10 Kartenwechsel (Activities, offene `.map`) | 1 Activity, 3 `.map` bzw. 0; Heap eifel +9 MB nach 10 (vor dem Fix: 11 Activities) | | ohne Leck |
| Track-Bild: Linie gegen MapLibre-Bild | ± 0,6 px an Start/Mitte/Ziel, Karte deckungsgleich (+0,4/+0,3 px) | Bezug | ± 2 px |

Vorher (Teil 3/4): Kaltstart OAM 7,5 s, weil Mapsforge die Trackpunkte las (5,3 s); seit Teil 5 legt auch Mapsforge die
Linien als Datei ab. Bildzeit O3 (Mengentest, Teil 3): Median 35 ms, p95 52 ms. MapLibre braucht im Container mehr
Native-Heap, weil die Grafik dort in Software läuft; auf dem Pixel ist das anders (Handtest).

Unterschiede, die bleiben:
- Mapsforge zoomt in ganzen Stufen (Kacheln als Bilder); MapLibre stufenlos.
- Kamerafahrten: Mapsforge mit eigener Fahrt (Mitte 800 ms, Drehung 300 ms, 30 Bilder/s, dreht erst ab 1°); MapLibre
  mit eigener Animation. Die Zwei-Finger-Drehung beendet bei Mapsforge das Folgen nicht („Frei gedreht“, folgt weiter).
- Nach dem Wechsel der Kartenart dreht MapLibre im Stand auf Norden, bis ein Kurs da ist (Todo 01a255e7-3cf8);
  Mapsforge behält die Drehung.
- Wechsel der Kartenart baut den Bildschirm neu auf (≈ 1–2 s). Dabei fand Teil 5 ein Leck: LocationManager hielt die
  Standort-Zuhörer und damit jede beendete Activity fest; behoben für beide Motoren (`DetachableLocationListener`).

## Wechsel-Vergleich (Pflicht vor dem Merge)
- APK-Größe: main 96 452 868 B → mit Mapsforge-Bibliothek 97 437 901 B (+0,95 MB, Teil 1) → Ende Teil 5 97 727 128 B (+1,27 MB gegen main; Bibliothek ≈ 0,95 MB, Rest eigener Code).
- Lizenz: Mapsforge LGPL-3.0 (Texte in `assets/licenses/`, `NOTICE.txt`), eingebauter Stil aus mapsforge-themes
  LGPL-3.0, AndroidSVG Apache-2.0. Weitergabe von APKs: offen, entscheidet der Eigentümer; Lizenztexte und
  Hinweis liegen in `assets/licenses/`. Die CI legt APKs nur ab, wenn der Schlüssel zum Unterschreiben da ist. Elevate
  (CC BY-NC-SA, Namensnennung) und die OpenAndroMaps-Karten liegen nie im APK oder Repo.
- Wartung: Maven Central führt `org.mapsforge` nur bis 0.25.0 (04.04.2025). Das Projekt ist aktiv (GitHub-Releases bis
  0.31.0 vom 28.10.2026, letzter Commit 07.12.2026), veröffentlicht aber nur noch zum Selbstbauen
  (`publishToMavenLocal`, Integration.md). Ein Update hieße: Bibliothek in der CI aus den Quellen bauen oder ein
  geprüftes Artefakt ins Repo legen. 0.25.0 deckt alles ab, was die App braucht (Drehen ab 0.22); Fehlerbehebungen
  danach sind nicht einzeln geprüft (z. B. 0.31.0 „TileRendererLayer rendert nach Entfernen und Wiedereinfügen nicht
  mehr“; die App fügt beim Kartenwechsel eine neue Ebene ein, nicht dieselbe wieder ein).
- Rückfall: MapLibre bleibt vollständig; ohne `.map`-Dateien wird Mapsforge nie geladen.

## Folgen
- ADR 0002 (Wanderkarte als PMTiles-Overlay) ist mit OpenAndroMaps + Elevate für Deutschland weitgehend abgedeckt;
  Entscheidung dazu bleibt beim Besitzer.
- Handtests HT11 ff. auf dem Pixel: Flüssigkeit von Zoom und Drehen, Kompass-Sensor, Zwei-Finger-Drehen, echtes GPS,
  Akku/Wärme, Browser-Download mit echtem Dokumentenwähler.
