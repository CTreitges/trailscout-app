# ADR 0001: Kartenbibliothek

- Status: entschieden
- Datum: 2026-11-30
- Entscheidung: MapLibre Native (Android)
- Entschieden von: Besitzer (Haltepunkt H2)

## Kontext
Die App braucht als Kern (M1) eine Offline-Karte mit eigenem Standort, aufgezeichneten Tracks und Punkten. Zur Wahl
standen Mapsforge + OpenAndroMaps (fertige freie Offline-Wanderkarten, CPU-Zeichnung) und MapLibre Native
(GPU-Vektorkarten, Offline-Daten und Stil selbst aufbauen). Mapsforge wäre der
schnellste Weg zu einer ersten Fassung.

## Entscheidung
Der Besitzer wählt **MapLibre Native**: flüssige, moderne Darstellung (Drehen, Zoomen, schräge Ansicht) ist für die
bessere Oberfläche wichtiger als der schnellere Start mit fertigen Wanderkarten.

## Folgen
- **Offline-Daten:** Vektorkacheln einer Region als eine lokale PMTiles-Datei (OSM-Basis, auf einem Server aus einem
  freien Gesamtbestand per Ausschnitt erzeugt); MapLibre Android liest lokale PMTiles ab Version 11.7
  (`pmtiles://file://…`). Offline-Pakete von MapLibre gelten nicht für PMTiles — Download einer Region in M3 ist
  deshalb ein Datei-Download.
- **Stil:** eigenes Stil-JSON auf Grundlage eines freien Stils, Schriften (Glyphs) und Symbole (Sprites) liegen lokal in
  der App, damit nichts aus dem Netz nachgeladen wird. Nichts aus anderen Apps.
- **Wanderwege, Höhenlinien, Schummerung:** hängen vom Kachelschema ab; in M1 prüfen, was der gewählte Bestand
  enthält. Fehlendes (Höhenlinien, Schummerung über Höhendaten) wandert nach M3.
- **Compose:** MapLibre über `AndroidView` oder die Bibliothek MapLibre Compose — Wahl im ersten M1-Schritt nach einem
  CI-Probebau.
- **Aufwand:** M1 wird um etwa 4–6 h länger (Daten, Stil, Offline-Ressourcen).
- **Kapselung:** Die Kartenschicht liegt hinter einer eigenen Schnittstelle; ein späterer Wechsel bleibt möglich.

Quellen: Context7 `/maplibre/maplibre-native` (PMTiles ab 11.7, keine Offline-Pakete für PMTiles),
`/mapsforge/mapsforge` (Vergleich).
