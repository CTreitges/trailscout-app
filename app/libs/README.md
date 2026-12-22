# Fremde Bibliotheken als Datei

## brouter-1.7.10-ro.jar
- Quelle: offizielles GitHub-Release https://github.com/abrensch/brouter/releases/tag/v1.7.10 (17.07.2026),
  Asset `brouter-1.7.10.zip`, SHA-256 `023fec3ba997758e8cd7ab9e1bae52e962af3f00b57683e3de86b84ffad01532`
  (gleich dem Asset-Digest von GitHub, geprüft 01.12.2026).
- Datei aus dem ZIP: `brouter-1.7.10/brouter-1.7.10-ro.jar`,
  SHA-256 `598b647f2384a22a43495de7aee44f31e037062ec9c317e3bcc58cf799dbd972` (Unit-Test `RoutingAssetsTest` prüft sie).
- Lizenz: MIT, `app/src/main/assets/licenses/brouter-MIT.txt` (aus dem Repo am Tag v1.7.10).
- Profile `hiking-mountain.brf`, `trekking.brf` und `lookups.dat` aus demselben ZIP (`profiles2/`), unverändert unter
  `app/src/main/assets/brouter/profiles2/`; Prüfsummen ebenfalls in `RoutingAssetsTest`.
- Aktualisieren: neues Release-ZIP in eigenen Ordner laden, Digest vergleichen, Datei und Prüfsummen hier und im Test
  ersetzen (ADR 0003, Bedrohungsmodell R1/R2).
