# ADR 0002: Wanderkarte (markierte Wanderwege, Höhenlinien, Schummerung)

- Status: zurückgestellt
- Datum: 2026-12-01 (entschieden 2026-12-08)
- Entscheidung: A1 + B1 + B2 wie empfohlen; TrailScout wird die Wanderkarte. Zurückgestellt bis nach dem Mapsforge/OpenAndroMaps-Vergleich, da OAM-Karten Wanderwege und Höhenlinien mitbringen
- Entschieden von: Besitzer (2026-12-08)
- Stand 08.12. abends: Der Vergleich ist abgeschlossen (ADR 0004, PR #39–#43). Ob A1 + B1 + B2 bleibt oder
  OpenAndroMaps + Elevate für Deutschland reicht, entscheidet der Besitzer (ADR 0004, Folgen).
- Grundlage: Daten-Probe auf einem Server (M1 Teil 6)

## Kontext
TrailScout soll auch als Wanderkarte dienen: markierte Wanderwege, Höhenlinien und Schummerung, offline auf dem
Handy. Bau erst nach den Handtests HT1–HT10.

Ausgangslage (ADR 0001): MapLibre Native 13.8 zeigt eine lokale Protomaps-PMTiles-Datei (`pmtiles://file://…`) mit
eigenem Stil. Geprüft am 01.12.:
- Die Protomaps-Basiskarte enthält **keine Wanderrouten und keine Höhenlinien**. Eine z14-Kachel bei Kall hat im Layer
  `roads` nur `kind`, `kind_detail`, `name`, `ref`, `oneway` (eigene Prüfung mit `tippecanoe-decode`); das Schema nennt
  die Layer boundaries, buildings, earth, landcover, landuse, places, pois, roads, transit, water [Q1].
- MapLibre Native liest `pmtiles://` für jeden Quelltyp, auch `raster-dem`; `encoding: terrarium` muss im Stil-JSON
  stehen [Q2]. `hillshade` gibt es seit Android 6.0, `color-relief` seit 13.0 [Q3].
- Höhenlinien zur Laufzeit kann MapLibre Native nicht erzeugen: der Vorschlag für eine native `contour`-Quelle wurde am
  15.05.2026 als „not planned“ geschlossen [Q4]. `maplibre-contour` gibt es nur für MapLibre GL JS [Q5]. Höhenlinien
  müssen also **vorab** als Kacheln erzeugt werden.
- Die Kartenschicht der App ist offen für weitere Quellen: eigene Ebenen hängen in `MapLibreLayers.attach` (seit dem
  Umbau auf `MapEngine`, ADR 0004) am geladenen Stil; eine Overlay-Quelle kann davor eingefügt werden (Checkpoint Teil 3→4).

## Daten-Probe (01.12.)
- **Wanderrouten:** Geofabrik-Extrakte Regierungsbezirk Köln + Rheinland-Pfalz (MD5 geprüft, 503 MB), Relationen
  `type=route` mit `route=hiking|foot` per pyosmium (`tools/hiking/extract_routes.py`, 2:27 min, 0,8 GB RAM) → GeoJSON
  21 MB mit 2 023 Routen (1 256 lokal `lwn`, 619 regional `rwn`, 40 national `nwn`, 17 international `iwn`) →
  tippecanoe 2.79 (3 s) → `eifel-hiking.pmtiles` **6,0 MB**, Layer `routes`, z8–14, Felder `osm_id`, `route`, `name`,
  `ref`, `network`, `osmc_symbol`, `color` (aus `osmc:symbol`/`colour`), `superroute` (Namen aller übergeordneten
  Relationen). Eifelsteig = OSM-Relation 1176757. tippecanoe ohne sudo gebaut (`apt-get download libsqlite3-dev`,
  `dpkg -x`, `make` mit eigenem Include-/Lib-Pfad).
- **Schummerung:** Ausschnitt aus Mapterhorn `planet.pmtiles` (Terrarium, WebP 512 px) für die Eifel-Grenzen:
  z0–12 = **44 MB** (geladen und gezeigt), z13 käme mit **122 MB** dazu (nur gemessen, `--dry-run`).
- **Sichtprobe:** MapLibre-GL-JS-Seite `tools/hiking/probe.html` mit dem App-Stil, nur auf 127.0.0.1. Angesehen:
  Übersicht (Eifelsteig rot), Ausschnitt Monschau (Nummern an den Wegen) und dieselbe Karte mit Schummerung.
- **Grenzen der Probe:** Ostbelgien und Nord-Luxemburg ohne Routen (nur deutsche Extrakte); mehrere Routen auf
  demselben Weg liegen übereinander, nur die oberste ist sichtbar; Farben aus `osmc:symbol` sind eine eigene,
  einfache Zuordnung; Höhenlinien nicht erzeugt (kein GDAL auf dem Server).

## Teil A — Markierte Wanderwege

### Option A1: Eigene Overlay-PMTiles aus OSM-Routenrelationen (Probe gebaut)
- **Datenquelle:** OSM-Relationen `route=hiking|foot` mit `network`, `ref`, `osmc:symbol` [Q6, Q7], aus
  Geofabrik-Extrakten (DE; für BE/LU zusätzlich `belgium`/`luxembourg`).
- **Werkzeug:** pyosmium-Skript + tippecanoe (BSD-2) [Q8]; alternativ tilemaker mit Relationen-Funktionen [Q9].
- **Lizenz:** ODbL, Quellenangabe „© OpenStreetMap-Mitwirkende“ (wie die Basiskarte).
- **Dateigröße Eifel:** 6,0 MB (gemessen).
- **Aufwand:** Datenweg steht (≈ 3 min auf einem Server). App: zweite Vektorquelle `pmtiles://file://…` im Stil, Ebenen
  für Linien/Nummern, Overlay-Dateien in der Kartenverwaltung erkennen (Metadaten `type=overlay`) und je Ebene
  ein-/ausschalten ≈ 1–1,5 Tage. Übereinanderliegende Routen (versetzte Linien) ≈ 0,5–1 Tag extra.
- **Offline mit MapLibre Native:** ja — gleiche Technik wie die Basiskarte [Q2].
- **Plus:** unabhängig von der Basiskarte aktualisierbar, klein, eigener Stil frei wählbar. **Minus:** zwei Dateien je
  Region, die zusammenpassen müssen.

### Option A2: Eigene Basiskarte mit Routen-Layer (ein Kachelschema)
- **Datenquelle:** wie A1, aber im selben Lauf wie die Basiskarte.
- **Werkzeug:** Planetiler (Apache 2.0) mit eigenem Java-Profil nach dem Muster `BikeRouteOverlay`; das YAML-Schema
  kommt nicht an Relations-Mitglieder heran [Q10]. Heap ≈ 0,5 × PBF-Größe [Q10].
- **Lizenz:** ODbL (Daten), Protomaps-Schema/Stil wie bisher.
- **Dateigröße Eifel:** ≈ 251 MB + 6 MB (Schätzung aus Basiskarte + Probe).
- **Aufwand:** hoch (≈ 2–3 Tage): Basiskarte nicht mehr fertig von Protomaps holen, sondern selbst bauen
  (Java-Profil pflegen, Protomaps-Schema nachziehen); jede Routen-Änderung heißt ganze Karte neu bauen.
- **Offline mit MapLibre Native:** ja, eine Datei.
- **Plus:** eine Datei je Region. **Minus:** eigener Kartenbau statt fertiger Basiskarte, größere Updates.

### Option A3: Fremde Wanderwege-Kacheln als zweite Kartenquelle
- **Datenquelle:** Raster-Overlay von Waymarked Trails (CC BY-SA 3.0 DE) [Q11] oder OpenTopoMap (CC BY-SA, Routen nicht
  als eigene Ebene gefunden) [Q12].
- **Werkzeug:** keins — Raster-Quelle im Stil.
- **Lizenz/Nutzung:** Massendownload „strongly discouraged“ (Waymarked Trails) [Q11], OpenTopoMap nur ohne starke
  Serverlast [Q12] → praktisch **nur online**.
- **Dateigröße Eifel:** entfällt (online) bzw. nicht erlaubt.
- **Aufwand:** gering (≈ 0,5 Tag).
- **Offline mit MapLibre Native:** nein (PMTiles-Quellen haben keine Offline-Pakete, Online-Kacheln wären nur Cache).
- **Plus:** sofort fertig, bewährte Darstellung. **Minus:** widerspricht „offline“, fremde Server, Raster unscharf.

## Teil B — Höhenlinien und Schummerung

### Option B1: Höhendaten als `raster-dem`-PMTiles (Schummerung in der App, Probe gebaut)
- **Datenquelle:** Mapterhorn-Ausschnitt (Terrarium, aus amtlichem DGM1 NRW dl-de/zero-2-0, RLP dl-de/by-2-0,
  Wallonie CC BY 4.0, Luxemburg CC0, sonst Copernicus GLO-30) [Q13].
- **Werkzeug:** `pmtiles extract … --bbox --maxzoom` (vorhanden).
- **Lizenz:** je Quelle; Pflichtvermerke u. a. „©GeoBasis-DE / LVermGeoRP <Jahr>“ und Copernicus-Vermerk [Q13, Q14].
- **Dateigröße Eifel:** 44 MB bis z12, 166 MB bis z13 (gemessen).
- **Aufwand:** ≈ 0,5–1 Tag (Quelle + `hillshade`-Ebene im Stil, Datei in der Kartenverwaltung, Quellenangaben).
- **Offline mit MapLibre Native:** ja (`raster-dem` aus `pmtiles://`, Terrarium im Stil-JSON) [Q2, Q3].
- **Plus:** klein, Gelände (nicht Baumkronen) in DE/BE/LU, später auch Höhenfarben (`color-relief`, ab 13.0).

### Option B2: Höhenlinien als eigene Vektor-PMTiles
- **Datenquelle:** dieselben Höhendaten wie B1 (oder DGM1 direkt).
- **Werkzeug:** `gdal_contour -i 10 -a ele` [Q15] → tippecanoe; GDAL auf dem Server nachzurüsten (z. B. Container-Abbild).
- **Lizenz:** wie die Höhendaten.
- **Dateigröße Eifel:** nicht gemessen; Schätzung 30–80 MB bei 10 m Abstand bis z14 (keine belastbare Quelle) — erste
  Aufgabe einer Folgeprobe.
- **Aufwand:** ≈ 1–1,5 Tage (Erzeugung, Glätten, Beschriftung der Höhen).
- **Offline mit MapLibre Native:** ja (Vektorquelle wie A1). Laufzeit-Erzeugung auf dem Handy gibt es nicht [Q4].
- **Plus:** scharf in jedem Zoom, beschriftbar. **Minus:** eigener Rechenschritt je Region.

### Option B3: Fertig gerenderte Raster-Schummerung/-Höhenlinien
- **Datenquelle:** Höhendaten wie B1, vorab zu Bildern gerechnet (eigene Raster-PMTiles).
- **Werkzeug:** GDAL (`gdaldem hillshade`) + Kachel-Werkzeug.
- **Lizenz:** wie Höhendaten.
- **Dateigröße Eifel:** größer als B1 (je Zoomstufe fertige Bilder; nicht gemessen).
- **Aufwand:** ≈ 1 Tag.
- **Offline mit MapLibre Native:** ja (`raster`).
- **Minus:** unscharf beim Zoomen, kein Drehen der Lichtquelle, Höhenlinien nicht beschriftbar — B1 + B2 können mehr.

## Empfehlung
**A1 + B1 + B2** (vom Besitzer am 08.12. gewählt):
1. Wanderwege als eigene Overlay-PMTiles (A1) — Probe zeigt: 6 MB, 3 min, Eifelsteig und lokale Netze vollständig.
2. Schummerung über `raster-dem` von Mapterhorn bis z12 (B1, 44 MB), z13 nur bei Bedarf.
3. Höhenlinien als Vektor-Overlay (B2) — vorher Folgeprobe mit gemessener Größe.

Damit liegen je Region bis zu vier Dateien vor (Basis, Wanderwege, Höhen, Höhenlinien). Die Kartenverwaltung aus M1
Teil 4 muss dafür Overlay-Dateien kennen und je Ebene schalten können. Nicht empfohlen: A3 (nicht offline), A2 (eigener
Kartenbau ohne Nutzen gegenüber A1), B3 (schlechter als B1 + B2).

## Folgen bei Annahme
- M3: Overlay-Dateien in Einstellungen → Karten (Ebenen Wanderwege, Schummerung, Höhenlinien je an/aus).
- Erzeugung als Skript in `tools/hiking/` (Region = Grenzen + Geofabrik-Extrakte), Dateien wie bisher auf einem Server.
- Quellenangaben in der App ergänzen (OSM, Mapterhorn und Höhen-Quellen).
- Offene Punkte: Belgien/Luxemburg-Extrakte, Darstellung übereinanderliegender Routen, Höhenlinien-Probe.

## Quellen
- Q1 Protomaps Basemap Layers — https://docs.protomaps.com/basemaps/layers
- Q2 Context7 `/maplibre/maplibre-native`, `platform/android/docs/data/PMTiles.md` (PMTiles ab 11.7, jeder Quelltyp,
  `raster-dem`-Encoding nur im Stil-JSON) — https://maplibre.org/maplibre-native/android/examples/data/PMTiles/
- Q3 MapLibre Style Spec, Sources/Layers (raster-dem, hillshade, color-relief) — https://maplibre.org/maplibre-style-spec/layers/
- Q4 maplibre-native Issue 4283 (geschlossen „not planned“, 15.05.2026) — https://github.com/maplibre/maplibre-native/issues/4283
- Q5 maplibre-contour — https://github.com/onthegomap/maplibre-contour
- Q6 OSM-Wiki `route=hiking` — https://wiki.openstreetmap.org/wiki/Tag:route%3Dhiking
- Q7 OSM-Wiki `osmc:symbol` — https://wiki.openstreetmap.org/wiki/Key:osmc:symbol
- Q8 tippecanoe — https://github.com/felt/tippecanoe ; Context7 `/protomaps/pmtiles` (MapLibre-GL-JS-Beispiel)
- Q9 tilemaker Relationen — https://github.com/systemed/tilemaker/blob/master/docs/RELATIONS.md
- Q10 Planetiler, `BikeRouteOverlay`, custommap — https://github.com/onthegomap/planetiler
- Q11 Waymarked Trails, „Legal and Usage Terms“ — https://github.com/waymarkedtrails/waymarkedtrails-website/blob/master/src/i18n/en-gb/helppages.yaml
- Q12 OpenTopoMap — https://opentopomap.org/about
- Q13 Mapterhorn Datenzugang und Quellen — https://mapterhorn.com/data-access/ , https://download.mapterhorn.com/attribution.json
- Q14 Copernicus DEM — https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM
- Q15 gdal_contour — https://gdal.org/en/stable/programs/gdal_contour.html
