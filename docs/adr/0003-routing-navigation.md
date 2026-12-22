# ADR 0003: Routing und Navigation (M2)

- Status: angenommen
- Datum: 2026-12-01
- Entscheidung: R1 — BRouter eingebettet über das Release-JAR; M2 geteilt in M2a/M2b (Besitzer,
  01.12.2026).
- Grundlage: Routing-Probe auf einem Server
- Umsetzung: M2a-Run (`feat/m2a-routing-engine` ff.); Ergebnis des Build-Spikes unten unter „Build-Spike“

> **Kurz**
> - **Frage:** Womit rechnet die App offline Routen — mit BRouter direkt in der App (R1) oder über die separate
>   BRouter-App (R2)?
> - **Empfehlung:** R1. Der Nutzer bedient nur eine App; die Probe rechnet echte Eifel-Routen in 0,1–0,6 s.
> - **Was man aufgibt:** R1 bringt fremden Code (eine 345-KB-Datei) in die App und eine eigene Kachel-Verwaltung.
>   R2 spart das, verlangt aber eine zweite App, in der der Nutzer selbst Daten lädt.
> - **Aufwand:** ganz M2 ≈ 25–34 h statt der geplanten 12–14 h → Vorschlag: M2 in zwei Teile teilen (unten).

Begriffe: *Segmente/Kacheln* = BRouter-Routingdaten je 5° × 5°; *Abbiege-Hinweis* = „links abbiegen“ samt Ort und
Winkel, aus dem die App eine Ansage macht; *AIDL* = Android-Schnittstelle, über die eine App einen Dienst einer anderen
App aufruft.

## Kontext
M2: Route planen mit Start, Ziel und Zwischenpunkten, Profile Wandern und Rad, offline;
Abbiege-Navigation mit Sprachansagen, Restzeit/-strecke und Neuberechnung bei Abweichung; Führung entlang eines
gespeicherten Tracks; Ortssuche und Koordinateneingabe; Standort einmalig teilen. Genutzt wird das beim
Wandern und Radfahren, oft ohne Netz. Die Planung empfiehlt bisher BRouter eingebettet; dieser ADR prüft das
mit einer Probe und stellt Alternativen daneben.

Ausgangslage: Karte mit MapLibre Native und lokalen PMTiles (ADR 0001), Wanderwege als Overlay (ADR 0002, entschieden, zurückgestellt),
Track-Aufzeichnung als Vordergrunddienst mit Standort (M1).

## Routing-Probe (01.12.)
- **Engine:** BRouter 1.7.10 vom 17.07.2026, offizielles GitHub-Release (SHA-256 gleich dem Asset-Digest) [Q1, Q2].
  Gestartet als `btools.server.RouteServer` mit `-Xmx1g`, nur auf 127.0.0.1, ein Java-Prozess (Java 17).
- **Daten:** Segmentkachel `E5_N50.rd5` (5–10° O, 50–55° N) von brouter.de, **183 MB**, Stand 01.12.2026 [Q3].
  Sie deckt Nord- und Mittel-Eifel; der Süden unter 50° N (Südeifel um Bitburg, Raum Trier) liegt in `E5_N45.rd5` mit
  **254 MB**. Die ganze Eifel aus ADR 0002 (49,85–50,85° N) braucht beide: **437 MB**. Daten aus OSM (ODbL,
  Quellenangabe „© OpenStreetMap-Mitwirkende“) mit eingerechneten Höhen.
- **Profile:** nur aus dem BRouter-Release (`profiles2/hiking-mountain.brf`, `trekking.brf`).
- **Routen** (GPX mit Abbiege-Hinweisen, `timode=3`, Rechenzeit am Client, warm):

| Route | Profil | Länge | Anstieg | Trackpunkte | Hinweise (davon geradeaus) | Rechenzeit |
|---|---|---|---|---|---|---|
| Nürburg → Hohe Acht | hiking-mountain | 9,6 km | 324 m | 414 | 32 (5) | 99 ms (kalt 309 ms laut Server-Log) |
| Adenau → Daun | trekking | 34,7 km | 560 m | 1 293 | 86 (7) | 572 ms |

- **Negativfälle (Antworten gespeichert, `docs/routing.md` Abschnitt 6):** Ziel außerhalb der geladenen Kacheln →
  `datafile E10_N50.rd5 not found`; Route Adenau → Bitburg über 50° N → `datafile E5_N45.rd5 not found`; Start mitten im
  Feld → BRouter zieht den Punkt auf den nächsten Weg (≈ 40 m) und rechnet normal.
- **Sichtprobe:** beide Routen mit Hinweisen über Basiskarte und Wanderwege-Overlay angesehen, die Wanderroute bis
  zum Gipfel. Probe-Weg: `docs/routing.md`.
- **Grenzen der Probe:** Server-Betrieb (ARM) — sie unterscheidet nicht zwischen R1 und R2 und sagt
  nichts über Bau mit AGP 9.5 und Rechenzeit auf dem Pixel; Hinweise nur gezählt und auf der Karte angesehen.

## Teil A — Offline-Routing

### Option R1: BRouter eingebettet als Bibliothek (Probe-Engine)
- **Lizenz:** MIT [Q2]. Profile liegen im selben Repo, keine eigene Lizenzangabe gefunden (→ MIT, Quelle nennen).
- **Einbau:** Der Routing-Kern sind reine Java-Module (`brouter-core`, `-mapaccess`, `-expressions`, `-util`,
  `-codec`) ohne Android-Abhängigkeit; die BRouter-App bindet genau diese ein [Q4]. Drei Wege:
  1. **Release-JAR als Datei** (`brouter-1.7.10-ro.jar`, 345 KB, Prüfsumme über das Release-ZIP) in `app/libs/` —
     einfachster Weg, kein fremdes Gradle. Enthält zusätzlich das ungenutzte Paket `btools/server` (R8 entfernt es).
  2. JitPack: 1.7.10 schlägt dort fehl, **1.7.9 baut** [Q5] — fremder Build-Dienst als Abhängigkeit.
  3. Quellcode als Git-Submodul — BRouters eigene Gradle-Skripte (`buildSrc` mit checkstyle/pmd) müssten unter
     AGP 9.5 mitlaufen; höchstes Risiko.
  Vorschlag: Weg 1.
- **App-Größe:** + ≈ 0,35 MB + Profile und `lookups.dat` ≈ 0,1 MB.
- **Datenformat und -größe Eifel:** `.rd5`-Kacheln von brouter.de, wöchentlich neu; 183 MB (Nord/Mitte) bzw. 437 MB
  (ganze Eifel) [Q3]. Eigene, kleinere Kacheln wären mit `brouter-map-creator` möglich — nicht geprüft.
- **Profile:** trekking, fastbike, hiking-mountain, shortest u. a. als `.brf`-Text; anpassbar über Profil-Variablen
  [Q6].
- **Abbiege-Hinweise:** direkt als Objekte im Ergebnis (`voiceHints`: Befehl TL/TR/TSLL/KL/RNDB …, Winkel, Abstand,
  Index im Track) [Q7, Q8] — kein Umweg über GPX. Zeitlimit über `RoutingEngine.doRun(maxRunningTime)` [Q22].
- **Aufwand (nur Routing-Teil):** ≈ 6–9 h: JAR einbinden und im CI-Build prüfen, Routing im Hintergrund (Coroutine),
  Kachel-Verwaltung (Download von brouter.de mit Größe/Datum, wie die Kartenverwaltung aus M1), Profile als Assets,
  Ergebnis → Route + Hinweise.
- **Wartung:** neue BRouter-Version (2–3 je Jahr) als neue JAR-Datei übernehmen; Kacheln bei Bedarf neu laden.
- **Plus:** eine App für den Nutzer, voller Zugriff auf Hinweise und Parameter, klein. **Minus:** fremde Binärdatei im
  Repo, Kachel-Download selbst bauen.

### Option R2: BRouter-App als separater Dienst (AIDL)
- **Lizenz:** MIT; die BRouter-App ist eine zweite Installation (Play Store/F-Droid; Release-APK 3,5 MB).
- **Einbau:** `IBRouterService.getTrackFromParams(Bundle)` liefert die Route als Text in GPX, KML oder JSON; Parameter
  `lonlats`, `profile` oder `v`+`fast`, eigene Profile per `remoteProfile`, `turnInstructionFormat`, `timode`,
  `nogos`, `maxRunningTime` (Standard 60 s) [Q9, Q10]. Der Dienst ist exportiert, läuft im eigenen Prozess, ohne
  Berechtigung; die eigene App braucht `<queries><package android:name="btools.routingapp"/></queries>` [Q11, Q12].
- **App-Größe:** eigene App + 0 MB; zusätzlich BRouter-App 3,5 MB.
- **Datenformat und -größe Eifel:** wie R1 (183/437 MB), Download in der BRouter-App.
- **Profile:** in der BRouter-App oder per `remoteProfile` aus der eigenen App [Q10].
- **Aufwand (nur Routing-Teil):** ≈ 5–7 h: Dienst binden, Fehlerfälle (App fehlt, Daten fehlen, Zeitüberschreitung),
  JSON/GPX lesen, Anleitung für den Nutzer.
- **Wartung:** BRouter-App aktualisiert sich selbst; Änderungen an der Schnittstelle träfen uns ohne Vorwarnung.
- **Plus:** kein fremder Code im Repo, Kachel-Verwaltung fertig. **Minus:** Nutzer bedient zwei Apps und lädt in der
  BRouter-App selbst Kacheln; ohne BRouter-App kein Routing.

### Option R3: GraphHopper eingebettet
- **Lizenz:** Apache 2.0; aktuell 11.1 [Q13].
- **Einbau:** „Offline routing is no longer officially supported“, Android-Demo nur bis Version 1.0 [Q13]; ein
  Navigationsanbieter hat sein GraphHopper-Offline-Routing eingestellt und ist zu BRouter gewechselt [Q14].
- **App-Größe:** nicht gemessen (GraphHopper-Kern mit Abhängigkeiten, deutlich größer als BRouter).
- **Datenformat und -größe Eifel:** eigener Graph, aus Geofabrik-PBF selbst zu bauen; Größe nicht gemessen.
- **Profile:** foot, hike, bike u. a., Anpassung per „Custom Model“ (JSON) [Q13].
- **Aufwand (nur Routing-Teil):** ≈ 20–30 h + Risiko (Speicherzugriff unter Android, Heap auf dem Gerät).
- **Wartung:** ohne offizielle Android-Unterstützung selbst zu tragen.
- **Plus:** gute Profil-Sprache. **Minus:** offline auf Android verwaist.

### Option R4: Valhalla mobil (+ Ferrostar)
- **Lizenz:** valhalla-mobile MIT [Q15], Ferrostar BSD [Q16].
- **Einbau:** valhalla-mobile 0.6.6 (16.11.2026) bringt Valhalla (C++) als Android-Bibliothek mit Routen und
  Map-Matching [Q15]. Ferrostar ist keine Engine, sondern eine Navigations-Oberfläche; offline nur über einen eigenen
  `CustomRouteProvider` [Q16].
- **App-Größe, Datenformat und -größe Eifel:** native Bibliothek + Valhalla-Kacheln, beides nicht gemessen; Kacheln
  selbst erzeugen (Valhalla-Werkzeuge auf einem Server).
- **Profile:** pedestrian, bicycle (Valhalla-Kostenmodelle).
- **Aufwand (nur Routing-Teil):** ≈ 25+ h (native Bibliothek, eigene Kachel-Erzeugung).
- **Wartung:** junges Projekt mit wenigen Beteiligten.

Nicht weiter betrachtet: OsmAnd-Routing (Code GPLv3, eigenes Kartenformat `.obf`, Routing fest mit der OsmAnd-App
verwoben) [Q17] — zu viel Fremdcode für eine Funktion, die BRouter klein liefert.

## Teil B — Navigation

### Abbiege-Hinweise und Sprachansagen
- Quelle der Hinweise ist die Engine (R1: `voiceHints` direkt; R2: JSON/GPX). Eigene Übersetzung der Befehle in
  deutsche Sätze („In 200 m links abbiegen“, „Halb rechts halten“, Kreisverkehr mit Ausfahrt) — Texte selbst
  geschrieben. „Geradeaus“-Hinweise (Probe: 5 bzw. 7) nur ansagen, wo der Weg sich gabelt.
- Ansagen mit Android-`TextToSpeech`, deutsche Offline-Stimme (`Voice.isNetworkConnectionRequired() == false`); fehlt
  sie, Hinweis mit `ACTION_INSTALL_TTS_DATA` [Q18]. Im Manifest `<queries>` für `TTS_SERVICE` [Q12]. Im Handtest im
  Flugmodus prüfen.
- Audio-Fokus `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` je Ansage (Musik wird leiser, nicht gestoppt); ab targetSdk 35 nur
  als Vordergrund-App oder mit laufendem Vordergrunddienst [Q19].
- Zeitpunkte (Vorschlag): Wandern bei ≈ 50 m und an der Stelle; Rad bei ≈ 150 m und ≈ 30 m. Wert im Handtest prüfen.
- **Bildschirm aus / Akku:** Navigation läuft im vorhandenen Vordergrunddienst (Typ `location`, M1-Aufzeichnung), der
  auch bei ausgeschaltetem Bildschirm Standort liefert und ansagen darf [Q20]; Standort-Intervall 1–2 s nur während
  der Navigation.

### Neuberechnung bei Abweichung
- Abweichung = Abstand zur Route > 30 m (Wandern) bzw. 50 m (Rad) für ≥ 10 s, nur mit Fixes mit Genauigkeit
  ≤ 25 m. Dann neu rechnen von der aktuellen Position zu den restlichen Zwischenpunkten (Probe: 0,1–0,6 s auf dem Server;
  Pixel-Zeit im Bau-Run messen, Zeitlimit setzen).
- **GPS springt:** einzelne Ausreißer (Sprung > 50 m in 1 s, schlechte Genauigkeit) verwerfen; Restzeit/-strecke über
  die Projektion auf die Route, nicht über rohe Fixes.

### Führung entlang eines gespeicherten Tracks
- Track aus der Bibliothek (M1) wählen → Projektion der Position auf den Track, Restdistanz entlang des Tracks,
  Warnung (Ton + Text) bei > 40 m Abstand, Hinweis „zurück zum Track“ mit Richtungspfeil.
- Abbiege-Ansagen für Tracks optional: aus der Track-Geometrie (Richtungswechsel > 45° nach Glättung) — eigene
  einfache Logik, erst nach Handtest der Routen-Ansagen.

## Teil C — Ortssuche
- **Online:** Photon (Apache 2.0, OSM-Daten ODbL) über `photon.komoot.io` mit `lang=de` und Standort-Bias; öffentliche
  Instanz „fair“ nutzen (für zwei Nutzer unkritisch), Quellenangabe OSM [Q21]. Datenschutz: Suchtext und ungefährer
  Standort gehen an komoot — Bias nur mit gerundeter Position. Self-Hosting (Planet ≈ 95 GB) lohnt nicht.
- **Offline:** Koordinateneingabe (Dezimalgrad und Grad/Minuten) immer. Namenssuche offline nur über einen eigenen
  Index (z. B. SQLite-FTS mit Orten, Gipfeln, Hütten aus demselben Geofabrik-Extrakt wie ADR 0002); Größe nicht
  gemessen — Folgeprobe, nicht Teil von M2.
- **Kein Netz:** Suchfeld zeigt „Ortssuche braucht Internet — Koordinaten gehen offline“ statt leerer Liste.

## Teil D — Standort teilen
- Knopf „Standort teilen“ → Teilen-Dialog (`ACTION_SEND`) mit Text: Koordinaten groß lesbar (Dezimal und Grad/Minuten),
  Genauigkeit, Uhrzeit, Kartenlink `https://www.openstreetmap.org/?mlat=…&mlon=…#map=17/…/…` und `geo:`-Link. Geht auch
  per SMS ohne Datennetz. Im Bildschirm selbst die Koordinaten in großer Schrift zum Vorlesen am Telefon.

## Negativfälle
| Fall | Verhalten (Vorschlag) |
|---|---|
| Keine Kachel für das Gebiet | Fehlertext der Engine („datafile … not found“, Probe) → Meldung „Routing-Daten für dieses Gebiet fehlen“ mit Knopf zum Laden |
| Route kreuzt eine Kachelgrenze (z. B. 50° N) | Vor dem Rechnen aus Start, Ziel und Zwischenpunkten die nötigen Kacheln bestimmen und fehlende zum Laden anbieten (Probe: Adenau → Bitburg scheitert ohne `E5_N45`) |
| Start/Ziel abseits von Wegen | Engine zieht auf den nächsten Weg (Probe ≈ 40 m); Rest als gestrichelte Luftlinie zeigen |
| Ziel nicht erreichbar / Zeitlimit | Zeitlimit (≈ 30 s), dann Meldung „Keine Route gefunden“ mit Vorschlag Zwischenpunkt oder anderes Profil |
| Kachel-Download bricht ab oder ist kaputt | In Temp-Datei laden, Größe gegen `Content-Length` prüfen, erst dann umbenennen; brouter.de nennt keine Prüfsumme |
| Speicher voll | Vor dem Download freien Platz gegen Kachelgröße prüfen, klare Meldung |
| Standortrecht fehlt / GPS aus | Planen geht (Start auf der Karte setzen), Navigation verlangt Standort mit Hinweis wie in M1 |
| GPS springt | Ausreißer verwerfen, Abweichung erst nach 10 s (Teil B) |
| Akku / Bildschirm aus | Vordergrunddienst `location`, Ansagen mit Audio-Fokus, Intervall nur in der Navigation erhöhen |
| Kein Netz für die Ortssuche | Koordinateneingabe, klare Meldung (Teil C) |

## Aufwand M2 gesamt (Schätzung mit R1)
| Teil | Stunden |
|---|---|
| Routing (Engine, Kacheln, Profile) | 6–9 |
| Planer-Oberfläche (Punkte setzen, Profil, Länge/Dauer/Höhenmeter) | 5–7 |
| Navigation (Hinweise → Ansagen, TTS, Abweichung, Neuberechnung) | 8–10 |
| Track-Führung | 3–4 |
| Ortssuche (Photon) + Koordinateneingabe | 2–3 |
| Standort teilen | 1 |
| **Summe** | **≈ 25–34** |

Geplant waren für M2 etwa 12–14 h — das reicht nicht. Vorschlag: **M2a** Routing, Planer, Koordinaten, Teilen
(≈ 13–18 h) und **M2b** Navigation mit Ansagen, Track-Führung, Photon (≈ 12–16 h), je mit eigenem Handtest.

## Empfehlung
**R1 — BRouter eingebettet über das Release-JAR**, vorbehaltlich eines kurzen Build-Spikes als erster Schritt des
Bau-Runs (JAR in CI mit AGP 9.5 bauen, eine Route im Unit-Test mit einer kleinen Kachel rechnen). Der Besitzer entscheidet.
1. Probe zeigt: echte Wander- und Radrouten in der Eifel offline in 0,1–0,6 s mit 32 bzw. 86 Hinweisen.
2. Eine App für den Nutzer, + 0,35 MB; Hinweise direkt aus der Engine für eigene deutsche Ansagen.
3. Daten: `E5_N50` (183 MB) sofort; fehlende Kacheln (z. B. `E5_N45`, 254 MB) erkennt die App an der Route und bietet
   sie an.
4. Navigation, Track-Führung, Ortssuche und Teilen wie in Teil B–D; M2 in M2a/M2b teilen.

Rückfall: R2, falls der Build-Spike scheitert (gleiche Daten, Hinweise über JSON). Nicht empfohlen: R3 (offline auf
Android nicht mehr unterstützt), R4 (native Bibliothek plus eigene Kachel-Erzeugung, viel Eigenbau).

## Folgen bei Annahme
- Planung: M2 in M2a/M2b teilen, Zeiten anpassen.
- M2-Bau-Run: Pakete `routing` (Engine-Wrapper, Kachel-Verwaltung, Profile), `navigation` (Hinweise → Ansagen,
  Abweichung, Track-Führung), `search` (Photon, Koordinaten); BRouter-JAR mit MIT-Lizenzdatei, Hinweis in den
  App-Lizenzen, Quellenangabe OSM für die Kacheln.
- Unit-Tests für Hinweis-Übersetzung, Abweichungslogik und Koordinaten-Parser (Abnahme M2).
- Handtest: 2-km-Runde zu Fuß und mit Rad im Flugmodus; Rechenzeit auf dem Pixel messen.
- Offene Punkte: Rechenzeit auf dem Pixel; eigene kleinere Kacheln (map-creator) nur, wenn 437 MB stören;
  Offline-Namensindex.

## Build-Spike (M2a Teil 1, 01.12.2026)
- **Einbau:** `brouter-1.7.10-ro.jar` (345 776 B, Java-11-Bytecode) als `implementation(files(...))`; Herkunft und
  Prüfsummen in `app/libs/README.md`, ein Unit-Test prüft sie. Profile `hiking-mountain.brf`, `trekking.brf` und
  `lookups.dat` unverändert aus demselben Release-ZIP. Kern-Paket `routing` ohne Android- und Netz-Importe (Test).
- **CI (AGP 9.5):** Build und Unit-Tests im ersten Versuch grün (PR #13). Echte Route Nürburg → Hohe Acht aus
  `E5_N50` im Unit-Test: 9 627 m, 32 Hinweise, 324 m Anstieg — gleich der Probe.
- **Container (Redroid, arm64 wie das Pixel):** dieselbe Route in der App kalt 1 218 ms (mit Profil-Kopie und
  -Parsen), warm 317 ms; Adenau → Daun (Rad) kalt 1 716 ms, warm 1 151 ms. Pixel-Zeit misst der Handtest.
- **Hinweise:** Die Felder von `VoiceHint` sind paketintern; die Brücke `btools.router.LcHintAccess` (eigener Code im
  selben Paket) liest sie. Bei einer neuen BRouter-Version prüft der Routen-Test die Hinweise.
- **Fehlerfälle:** fehlende Kachel → Name der Kachel; Zeitlimit; kaputte/abgeschnittene Kachel → Fehlermeldung
  („lookup version mismatch“, „file … too short“) statt Absturz; Abbrechen über `RoutingEngine.terminate()`.

## Quellen
- Q1 BRouter-Releases (v1.7.10, 17.07.2026, Asset-Digest) — https://github.com/abrensch/brouter/releases
- Q2 BRouter-Repo, Lizenz MIT — https://github.com/abrensch/brouter
- Q3 Segmente `segments4` (E5_N50 183 094 016 B, E5_N45 254 025 247 B, Stand 01.12.2026) — https://brouter.de/brouter/segments4/
- Q4 BRouter-App `build.gradle` (Module mapaccess/core/expressions/util), Modul-`build.gradle` ohne Android — https://github.com/abrensch/brouter/blob/master/brouter-routing-app/build.gradle
- Q5 JitPack-Build-Status BRouter (1.7.10 „Error“, `latestOk` v1.7.9) — https://jitpack.io/api/builds/com.github.abrensch/brouter/latest
- Q6 Profile und Profil-Variablen — https://github.com/abrensch/brouter/blob/master/docs/developers/profile_developers_guide.md , https://github.com/abrensch/brouter/tree/master/misc/profiles2
- Q7 Context7 `/abrensch/brouter`, `docs/features/voicehints.md` (Befehle TL, TR, KL, RNDB …) — https://github.com/abrensch/brouter/blob/master/docs/features/voicehints.md
- Q8 Context7 `/abrensch/brouter`, `FormatJson.java` (voiceHints mit Index, Befehl, Abstand, Winkel) und `ServerHandler.java` (timode 0–7, format)
- Q9 Context7 `/abrensch/brouter`, `docs/developers/android_service.md` — https://github.com/abrensch/brouter/blob/master/docs/developers/android_service.md
- Q10 `IBRouterService.aidl` (trackFormat kml|gpx|json, remoteProfile, maxRunningTime) — https://github.com/abrensch/brouter/blob/master/brouter-routing-app/src/main/aidl/btools/routingapp/IBRouterService.aidl
- Q11 BRouter-App `AndroidManifest.xml` (`.BRouterService` exportiert, Prozess `:brouter_service`) — https://github.com/abrensch/brouter/blob/master/brouter-routing-app/src/main/AndroidManifest.xml
- Q12 Android Package Visibility — https://developer.android.com/training/package-visibility/use-cases
- Q13 GraphHopper README (Offline-Routing nicht mehr unterstützt, Issue 1940) — https://github.com/graphhopper/graphhopper
- Q14 Kurviger-Forum, Abkündigung GraphHopper-Offline — https://forum.kurviger.com/t/app-offline-routing-graphhopper-deprecation/4334
- Q15 valhalla-mobile (Release 0.6.6) — https://github.com/Rallista/valhalla-mobile
- Q16 Ferrostar, Route-Provider — https://stadiamaps.github.io/ferrostar/route-providers.html
- Q17 OsmAnd-Lizenz — https://github.com/osmandapp/OsmAnd/blob/master/LICENSE
- Q18 Android `Voice`, `TextToSpeech.Engine` — https://developer.android.com/reference/android/speech/tts/Voice
- Q19 Android Audio-Fokus — https://developer.android.com/media/optimize/audio-focus
- Q20 Vordergrunddienst-Typen (`location`) — https://developer.android.com/develop/background-work/services/fgs/service-types
- Q21 Photon — https://photon.komoot.io/ , https://github.com/komoot/photon
- Q22 `RoutingEngine.java` (`doRun(long maxRunningTime)`) — https://github.com/abrensch/brouter/blob/master/brouter-core/src/main/java/btools/router/RoutingEngine.java
