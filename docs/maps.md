# Offline-Karten (PMTiles und OpenAndroMaps)

Die App zeigt zwei Kartenarten: `.pmtiles`-Dateien (Vektorkacheln, OSM-Daten von Protomaps; gezeichnet mit MapLibre,
`docs/adr/0001-map-library.md`) und OpenAndroMaps-Karten (`.map`, gezeichnet mit Mapsforge, `docs/adr/0004-mapsforge.md`).
Den Kartenmotor wählt die App nach der Kartenart; die Auswahl steht in den Einstellungen unter „Karten“.

## OpenAndroMaps in der App
1. Einstellungen → Karten → **Karten holen (openandromaps.org)**: öffnet die Downloadseite im Browser (nie einen
   Direktlink, OpenAndroMaps erlaubt keine).
2. Die geladene ZIP (z. B. `Germany-Mid.zip`, 1,5–1,9 GB) mit **Karte hinzufügen** wählen oder in den Downloads mit
   TrailScout öffnen. Die App entpackt beim Lesen (keine Kopie der ZIP), prüft vorher den freien Platz und meldet
   kaputte ZIPs, ZIPs ohne `.map` und zu wenig Speicher; Reste (`.part`) räumt sie weg.
3. Alle `.map`-Teile zusammen bilden **eine** Karte „OpenAndroMaps“; die Deutschland-Teile wachsen an den Grenzen
   nahtlos zusammen. Jeder Teil lässt sich einzeln löschen.
4. Stil: Elevate-ZIP genauso hinzufügen (fest auf das Stilmenü „Wandern“); ohne Elevate zeichnet die App mit dem
   eingebauten Mapsforge-Stil.
5. Karten und Stil liegen nicht in der Sicherung (Backup) und nie im APK; Quellenangabe auf der Karte und im Track-Bild:
   „© OpenStreetMap-Mitwirkende · OpenAndroMaps“. Elevate ist CC BY-NC-SA (privat erlaubt, Namensnennung).

Gemessen im Container (Teil 5, Zahlen und Unterschiede zu MapLibre): `docs/adr/0004-mapsforge.md`.

## Höhendaten (Paket `elevation/`, Verwaltung in `elevation/files/`)
Grundlage für Bergschatten und Höhenangaben ohne Netz. Laden und löschen: „Einstellungen“ → „Karten und Daten“ →
„Höhendaten“, angeboten wird die Gegend der Kartenmitte. Ein- und ausschalten: „Menü“ → „Karte“ → „Berge schattieren“
(nur OpenAndroMaps, Zoom 9 bis 17; ab Werk aus, siehe `AppSettings.shadeHills`).
- Herkunft: „Terrain Tiles“ von Mapzen, Format „skadi“, `https://elevation-tiles-prod.s3.amazonaws.com/skadi/N50/N50E006.hgt.gz`.
  Ein Gebiet ist 1° × 1° groß, gepackt meist 5–10 MB, entpackt immer 25 934 402 Bytes; ein Wert je Bogensekunde (rund 30 m).
- Name = Südwest-Ecke: `N50E006` reicht von 50 bis 51° N und 6 bis 7° O.
- Netzweg und Abwehr: `docs/threat-model.md` Abschnitt E1–E9.

**Quellenvermerk (Pflicht, weil die App Bergschatten zeigt), wörtlich in `assets/licenses/NOTICE.txt`:**
```
Höhendaten (lädt der Nutzer selbst): Mapzen Terrain Tiles, von TrailScout verändert (Bergschatten, gemittelte Höhen).
  Produced using Copernicus data and information funded by the European Union - EU-DEM layers.
  Global ETOPO1 terrain data U.S. National Oceanic and Atmospheric Administration.
  United States 3DEP (formerly NED) and global GMTED2010 and SRTM terrain data courtesy of the U.S. Geological Survey.
  Austria terrain data © offene Daten Österreichs - Digitales Geländemodell (DGM) Österreich.
  Norway terrain data © Kartverket.
  United Kingdom terrain data © Environment Agency copyright and/or database right 2015. All rights reserved.
  ArcticDEM terrain data DEM(s) were created from DigitalGlobe, Inc., imagery and funded under National Science
  Foundation awards 1043681, 1559691, and 1542736.
  Australia terrain data © Commonwealth of Australia (Geoscience Australia) 2017.
  Canada terrain data contains information licensed under the Open Government Licence - Canada.
  Mexico terrain data source: INEGI, Continental relief, 2016.
  New Zealand terrain data Copyright 2011 Crown copyright (c) Land Information New Zealand and the New Zealand
  Government (All rights reserved).
```

| Quelle | Bedingung | Gelesen am 22.12.2026 |
|---|---|---|
| EU-DEM (Copernicus) | Frei nutzbar (Verordnung (EU) Nr. 1159/2013). Pflicht: der englische Satz oben, wörtlich; Veränderungen nennen; nicht den Eindruck erwecken, die EU unterstütze die App | [EEA, EU-DEM, Archivstand 20.12.2016](https://web.archive.org/web/20161220200812/http://www.eea.europa.eu/data-and-maps/data/eu-dem); heutige Fassung der Regeln: [Copernicus Land, Data policy](https://land.copernicus.eu/en/data-policy) |
| SRTM (NASA/USGS) | Gemeinfrei, ohne Einschränkung nutzbar; um Nennung wird gebeten | [USGS EROS, Data Citation, Archivstand 2023](https://web.archive.org/web/2023/https://www.usgs.gov/centers/eros/data-citation), [LP DAAC, Archivstand 21.02.2024](https://web.archive.org/web/20240221203522/https://lpdaac.usgs.gov/data/data-citation-and-policies/) |
| ETOPO1 (NOAA), GMTED2010 (USGS) und Länderquellen | Nennung mit dem Satz oben | [joerd, attribution.md](https://github.com/tilezen/joerd/blob/master/docs/attribution.md), [data-sources.md](https://github.com/tilezen/joerd/blob/master/docs/data-sources.md) |
| Mapzen Terrain Tiles | Nennung „Mapzen“ und der Quellen | [Registry of Open Data on AWS](https://registry.opendata.aws/terrain-tiles/) → [joerd, attribution.md](https://github.com/tilezen/joerd/blob/master/docs/attribution.md) |

Welche Quelle in einem Gebiet steckt, sagt die Datei nicht; darum stehen immer alle Sätze da. Die Seiten von EEA und
USGS ließen sich am 22.12.2026 nicht direkt lesen, darum die Archivstände. Der Vermerk enthält alle Quellen aus
`attribution.md`, weil die App jedes Gebiet unter der Kartenmitte anbietet. Für Deutschland und die meisten Nachbarn sind
es EU-DEM, SRTM, GMTED2010 und ETOPO1; Österreich, Großbritannien und Norwegen haben eigene Quellen.

## PMTiles-Karte in der App hinzufügen
1. `.pmtiles`-Datei aufs Handy legen (z. B. Ordner „Download“).
2. In der App unten **Karte hinzufügen** tippen und die Datei wählen.
3. Die App kopiert sie in ihren eigenen Ordner (dauert bei 250 MB etwa eine halbe Minute) und springt auf die Kartenmitte.

## Neue Region erzeugen
Werkzeug: `~/.local/opt/go-pmtiles-1.31.2/pmtiles` (SHA256 geprüft). Grenzen als `West,Süd,Ost,Nord` in Grad:
```
~/.local/opt/go-pmtiles-1.31.2/pmtiles extract https://build.protomaps.com/<JJJJMMTT>.pmtiles \
  <kartenordner>/<name>.pmtiles --bbox=<W>,<S>,<O>,<N>
```
Aktuelle Build-Namen: `curl -s https://build-metadata.protomaps.dev/builds.json` (letzter Eintrag `key`).
Vorher mit `--dry-run` die Größe prüfen.

| Region | Datei | Grenzen | Größe | OSM-Stand |
|---|---|---|---|---|
| Eifel (Aachen–Koblenz, Bonn–Trier) | `eifel.pmtiles` | 5.85,49.85,7.45,50.85 | 251 MB | 2026-11-29 |

## Grenzen des aktuellen Stils
- Wege und Pfade sind enthalten. Markierte Wanderrouten fehlen: der Straßenlayer hat keine Netz-Felder (geprüft
  01.12., nur `kind`, `kind_detail`, `name`, `ref`, `oneway`). Höhenlinien und Schummerung fehlen ebenfalls — siehe
  „Wanderkarte (Probe)“ und `docs/adr/0002-hiking-map.md`.
- Schriften und Symbole liegen in der App, die Karte braucht kein Netz.

## Wanderkarte (Probe)
Vorschlag und Optionen: `docs/adr/0002-hiking-map.md` (Status zurückgestellt, der Besitzer entscheidet). Noch nicht in der App.

| Ebene | Datei | Größe | Quelle |
|---|---|---|---|
| Wanderrouten (Layer `routes`, z8–14) | `eifel-hiking.pmtiles` | 6,0 MB | OSM `route=hiking\|foot`, Geofabrik 2026-12-01 |
| Höhen für Schummerung (Terrarium, z0–12) | `eifel-dem-z12.pmtiles` | 44 MB | Mapterhorn |

Wanderrouten neu erzeugen (Downloads je Lauf in einen neuen, leeren Ordner). Werkzeuge:
`PMT=~/.local/opt/go-pmtiles-1.31.2/pmtiles`, `TC=<pfad>/tippecanoe`
(tippecanoe 2.79.0 aus der Quelle gebaut, Weg in ADR 0002):
1. Geofabrik-Extrakte (`…/koeln-regbez-latest.osm.pbf`, `…/rheinland-pfalz-latest.osm.pbf`) mit `curl -L` holen, `.md5` prüfen.
2. `python3 -P -X utf8 tools/hiking/extract_routes.py eifel-hiking.geojson 5.85,49.85,7.45,50.85 <pbf> <pbf>`
   (braucht `pip install --user osmium==4.3.2`).
3. `$TC -o eifel-hiking.pmtiles -l routes -Z8 -z14 --no-feature-limit --no-tile-size-limit --simplification=2
   --clip-bounding-box=5.85,49.85,7.45,50.85 eifel-hiking.geojson`

Höhen: `$PMT extract https://download.mapterhorn.com/planet.pmtiles eifel-dem-z12.pmtiles --bbox=5.85,49.85,7.45,50.85 --maxzoom=12`.

Ansehen ohne App: `tools/hiking/probe.html` über zwei Server nur auf 127.0.0.1 —
`$PMT serve <kartenordner> --interface=127.0.0.1 --port=8077 --cors=http://127.0.0.1:8078 --public-url=http://127.0.0.1:8077`
und ein statischer Server auf 8078 mit `probe.html`, `style/`, `glyphs/`, `sprites/` (Verweise auf `app/src/main/assets`);
Aufruf `http://127.0.0.1:8078/probe.html?center=6.62,50.48&zoom=9.3` (`&hillshade=1` für Schummerung).
