# Routing-Probe (M2-Vorschlag)

Probe zu `docs/adr/0003-routing-navigation.md`: BRouter rechnet offline auf einem Server zwei Routen in der Eifel.
Alles nur auf 127.0.0.1, höchstens ein Java-Prozess, kein Gradle.

## 1. Downloads (untrusted, je eigener Ordner)
- BRouter-Release: `gh api repos/abrensch/brouter/releases/latest` nennt Datei und `sha256`-Digest; ZIP in einen
  frischen `mktemp -d`-Ordner laden, `sha256sum` vergleichen, `unzip -l` auf `..`/absolute Pfade prüfen, entpacken.
  Gebraucht werden `brouter-<v>-all.jar` und `profiles2/` (Profile nur aus dem Release).
- Segmente: `https://brouter.de/brouter/segments4/E5_N50.rd5` (Nord-/Mitteleifel, 183 MB); Südeifel zusätzlich
  `E5_N45.rd5` (254 MB). brouter.de nennt keine Prüfsumme → Größe gegen `Content-Length` prüfen, eigene SHA-256 notieren.

## 2. Server starten
`java -Xmx1g -cp brouter-1.7.10-all.jar btools.server.RouteServer <segmentordner> <profiles2> <leerer-ordner> 17777 1 127.0.0.1`
(6. Argument = Bind-Adresse). Prüfen: `ss -ltnp | grep 17777` zeigt nur `127.0.0.1`.

## 3. Routen holen und prüfen
- `python3 -I tools/routing/probe_routes.py <ausgabe>` → `hike.gpx` (hiking-mountain, Nürburg → Hohe Acht),
  `bike.gpx` (trekking, Adenau → Daun), `timing.json`. Anfrage:
  `/brouter?lonlats=<lon,lat|lon,lat>&profile=<p>&alternativeidx=0&format=gpx&timode=3`.
- `python3 tools/routing/probe_check.py <ausgabe>` → `routes 2, … -> OK` (je ≥ 50 Trackpunkte, ≥ 3 Abbiege-Hinweise).
- Abbiege-Hinweise stehen bei `timode=3` als `<rte><rtept>` mit `<extensions><turn>TL</turn><turn-angle>`.

## 4. Ansehen
Wie die Wanderkarten-Probe (`docs/maps.md`): `pmtiles serve <kartenordner>` auf 127.0.0.1:8077 und ein
statischer Server auf 127.0.0.1:8078 mit `tools/routing/probe.html`, `hike.gpx`, `bike.gpx` und Verweisen `style/`,
`glyphs/`, `sprites/` auf `app/src/main/assets`. Aufruf `http://127.0.0.1:8078/probe.html`.

## 5. Aufräumen
Server per gespeicherter PID beenden (`kill <pid>`), danach `ss -ltnp` ohne 17777/8077/8078.

## 6. Negativfälle (Antworten des Servers, 01.12.2026)
| Anfrage (`lonlats`, Profil) | Antwort |
|---|---|
| `6.9524,50.3434\|10.5,50.5`, trekking (Ziel in fehlender Kachel) | `datafile E10_N50.rd5 not found` |
| `6.9339,50.3838\|6.5269,49.9667`, trekking (Adenau → Bitburg, über 50° N) | `datafile E5_N45.rd5 not found` |
| `6.9700,50.3600\|7.0115,50.3864`, hiking-mountain (Start im Feld) | Route; erster Trackpunkt `6.970342,50.359731` (≈ 40 m entfernt, auf dem nächsten Weg) |

## Ergebnis 01.12.2026 (BRouter 1.7.10)
| Route | Länge | Trackpunkte | Hinweise (davon geradeaus) | Rechenzeit |
|---|---|---|---|---|
| Nürburg → Hohe Acht (hiking-mountain) | 9,6 km | 414 | 32 (5) | 99 ms |
| Adenau → Daun (trekking) | 34,7 km | 1 293 | 86 (7) | 572 ms |
