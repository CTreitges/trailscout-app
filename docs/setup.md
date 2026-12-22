# Setup — Werkzeuge für TrailScout

Android-Builds laufen in GitHub Actions. Geprüft wird die App in einem Android-Container auf einem ARM-Server (aarch64, Linux).

## 1. Python-Werkzeuge
Python 3.12, für die Tests `pip install pytest pillow numpy`, dann `python3 -m pytest tools -q` (derselbe Lauf wie im
CI-Job `docs-tools`).

## 2. Redroid (Android 14 im Container)
Einmalig als Administrator: adb für die eigene Architektur installieren, das binder-Modul dauerhaft laden, den Nutzer in
die Gruppe `docker` aufnehmen.
```
sudo apt-get install -y adb
sudo sh -c 'echo "options binder_linux devices=binder,hwbinder,vndbinder" > /etc/modprobe.d/redroid.conf; echo binder_linux > /etc/modules-load.d/redroid.conf; modprobe binder_linux devices=binder,hwbinder,vndbinder'
```
- `/dev/binder` erscheint nicht (Kernel nutzt binderfs) — normal, Redroid hängt binderfs selbst ein.
- In einer schon laufenden Shell greift die Gruppe erst mit `sg docker -c '<befehl>'` oder nach neuem Login.
Container (Pixel-9-Auflösung 1080 × 2424, 420 dpi; adb nur auf 127.0.0.1):
```
docker run -d --name redroid --privileged --restart unless-stopped --memory 4g \
  -p 127.0.0.1:5555:5555 -v <datenordner>:/data \
  redroid/redroid:14.0.0-240527 \
  androidboot.redroid_width=1080 androidboot.redroid_height=2424 androidboot.redroid_dpi=420
/usr/bin/adb connect 127.0.0.1:5555
```
- Nach einem Neustart des Servers lädt `/etc/modules-load.d/redroid.conf` das Modul, Docker startet den Container neu.
- Prüfen: `ss -ltnH 'sport = :5555'` → nur `127.0.0.1:5555`.

## 3. adb auf ARM
Das adb aus dem Android-SDK gibt es für Linux nur als x86-Programm. Auf einem ARM-Server darum immer das adb der Distribution
nehmen (`/usr/bin/adb`); so ist es auch in `tools/container/` voreingestellt.

## 4. Bildschirm des Containers ansehen
Mit `scrcpy -s 127.0.0.1:5555 --max-size 1200`. Läuft der Container auf einem anderen Rechner, vorher Port 5555 per
SSH-Tunnel auf den eigenen Rechner holen, nie offen ins Netz stellen.

## 5. App bauen
- Nur in CI: `.github/workflows/build.yml`. Vier Jobs: `docs-tools` prüft die Werkzeuge, `key` meldet nur, ob der Schlüssel da ist, `android` baut
  `assembleDebug`, `assembleRelease` und `testDebugUnitTest` ohne Schlüssel, `sign` unterschreibt beide APKs und prüft sie mit
  `tools/apk_check.py`. Ein roter Job hinterlässt keine signierte APK. Ein neuer Push bricht den alten Lauf desselben Zweigs ab.
- Zwei Fassungen, gleiches Paket, gleicher Schlüssel:

| Artefakt | Wofür | Unterschied |
|---|---|---|
| `app-release` | Handy | Endfassung: Daten per USB nicht auslesbar, keine Probe-Bildschirme |
| `app-debug` | Container-Werkzeuge (§6) | auslesbar (`run-as`), mit Probe-Bildschirmen und Messzeilen; nie aufs Handy |

- Fassung: `versionCode` = Laufnummer von `build.yml`, steigt also mit jedem Lauf; `versionName` = `1.0.0-<Commit-Kürzel>`.
  `build.yml` nicht umbenennen: die Laufnummer finge bei 1 an, und das Handy lehnt niedrigere Nummern ab. Ein lokaler Bau heißt
  `1.0.0-lokal` mit Nummer 1; `TS_VERSION_CODE` und `TS_COMMIT` setzen beides.
- Die einzige Quelle fürs Handy ist das öffentliche Repo `CTreitges/trailscout-app`, nie ein zweites. Der Laufzähler des Repos ist
  der `versionCode`, und eine einmal installierte höhere Nummer sperrt alle niedrigeren: Käme eine APK aus einem Repo mit höherem
  Zähler aufs Handy, ließe sich danach keine aus dem anderen mehr als Update einspielen.
- APK holen: `python3 tools/fetch_apk.py` lädt `app-release` nur aus dem neuesten grünen push-Lauf auf main und legt sie erst ab,
  wenn Signatur, Paket, Laufnummer und Commit stimmen und sie nicht auslesbar ist (braucht das Android-SDK: `apksigner`,
  `apkanalyzer`). `--debug` holt die Fassung für den Container. Nie `gh run download` ohne Lauf-Id: das
  nimmt das neueste Artefakt irgendeines Zweigs, auch das eines offenen PR (TS-SEC-05). Signierte APKs bleiben 3 Tage
  abrufbar; danach den neuesten Lauf auf main in GitHub mit allen Jobs neu starten
  („Re-run all jobs“; die nicht unterschriebenen APKs bleiben nur 1 Tag) und dann laden.
- Aufs Handy: `adb install -r <apk>` (Update behält die Daten). **Vor dem ersten Wechsel von der Entwickler- zur Endfassung in
  der App eine Sicherung anlegen** und die Datei vom Handy kopieren: danach kommt `adb run-as` nicht mehr an die Daten.
  Meldet adb `INSTALL_FAILED_VERSION_DOWNGRADE`, ist die APK älter als die App auf dem Gerät: neuere APK holen, nie
  deinstallieren (Datenverlust). Im Container darf eine ältere Entwickler-Fassung mit `adb install -r -d` zurück.
- Aktionen in `build.yml` stehen auf Commit-Hashes mit der Version als Kommentar. Anheben: Hash der neuen Version mit
  `gh api repos/<owner>/<repo>/commits/<version> --jq .sha` nachlesen, Hash und Kommentar zusammen ändern.
- Signatur: fester Schlüssel, der Job `sign` liest ihn aus den Repo-Secrets `LC_KEYSTORE_BASE64` und `LC_KEYSTORE_PASSWORD`;
  geprüft wird der Zertifikat-Fingerabdruck (SHA-256 `db7fe3b8…feca7f`). Fehlen beide Secrets (Fork, Kopie
  des Repos), laufen Bau und Tests vollständig, `sign` wird übersprungen und der Lauf bleibt grün; dann steht dort „Keine APK
  abgelegt, Schlüssel fehlt.“ und es gibt keine APK zum Laden, auch keine ohne Unterschrift. Fehlt nur eines, wird der Lauf rot.
  Ausnahme ist die Repo-Variable `TS_UNSIGNED_APK` (Standard: aus): Mit dem Wert `true` legt ein grüner Lauf ohne Schlüssel die
  unsignierte Release-Fassung einen Tag lang als `unsigned-release-apk` ab, damit sie lokal unterschrieben werden kann. Die
  Debug-Fassung bleibt draußen, denn mit Gradles Wegwerf-Unterschrift könnte sie jeder installieren, der das Artefakt lädt.
  Geht der Schlüssel verloren, lässt sich die App nur nach
  Deinstallation (Datenverlust) aktualisieren — Kopie an einem sicheren Ort aufbewahren.

## 6. Prüfen im Container (`tools/container/`)
Werkzeuge für die Prüfung im Container, Tests in `tools/container/test_container_tools.py` (gefälschtes adb,
laufen im CI-Job docs-tools). adb-Pfad und Gerät per `TS_ADB` / `TS_SERIAL` (Standard `/usr/bin/adb`, `127.0.0.1:5555`).

| Zweck | Befehl |
|---|---|
| Vorprüfung vor jedem Container-Schritt: fremde Mock-GPS-/scrcpy-Prozesse (auch namenlose Einspeise-Schleifen, ≈ 2,5 s Beobachtung), Gerät, Bestand | `python3 tools/container/preflight.py` (Exit 1 bei Fremdprozess) |
| Bestand zählen, Datenerhalt vor/nach Update | `python3 tools/container/count.py --out vorher.txt`, danach `--compare vorher.txt` |
| Foto mit Herkunft (APK-sha256 in `manifest.tsv` im Fotoordner, `SCREENS` in `common.py`) | `python3 tools/container/snap.py <präfix> <name> --small <ordner>` |
| Fotos stammen aus der installierten APK | `python3 tools/container/photos_check.py <fotoordner>/<präfix>-*.png` (Exit 1 = veraltet) |
| Oberfläche lesen, Touch-Ziele in dp, antippen | `python3 tools/container/ui.py dump`, `… bounds`, `… tap "<Text>"` |
| Mock-GPS-Fahrt, Punkt, Provider entfernen | `python3 tools/container/drive.py route <datei> [--loop]`, `… point <lat> <lon> [--accuracy <m>]`, `… stop` |
| Folgen und Drehen messen (OpenAndroMaps-Karte, „Folgen“ an, Drehmodus „Fahrtrichtung“; Messzeilen „Kamera“ Tag TsFollow, die App schreibt sie nur nach `adb shell setprop log.tag.TsFollow VERBOSE` — das Werkzeug setzt es): gerade Mock-GPS-Fahrt, dann Wischer; Drehen zählt an den letzten drei Positionen (davor schwingt der Kurs-Tiefpass ein) | `python3 tools/container/follow_check.py [--course 60] [--step 30] [--points 12] [--log <datei>]` (Exit 1 über 8 px / 3° oder wenn die Geste das Folgen nicht beendet) |
| Zwei-Finger-Drehung (scrcpy-Server 5.0.1, `adb forward tcp:27183 localabstract:scrcpy`) | `python3 tools/container/twofinger.py <grad> [cx cy radius [nachziehen_px]]` (mit nachziehen_px läuft der Griff in ein Verschieben mit dem letzten Finger aus) |
| Kaltstart messen: App-Start bis die Tracklinien gesetzt sind (Messzeile „Neu-Lesen“, Median) | `python3 tools/container/startup.py [--runs 3]` |
| Zwei Fotos vergleichen (Gleichstand vor/nach einem Umbau, ohne Statusleiste; braucht Pillow) | `python3 tools/container/same.py <vorher.png> <nachher.png> [--max-share 0.001]` |
| Kartenimport messen: Dauer und Speicherspitze im App-Ordner bis die Zieldatei fertig ist (tippt mit `--tap` selbst) | `python3 tools/container/import_watch.py <ziel.map> [--tap "<Dateiname>"] [--dir files/oam]` |
| Bildzeit beim Schwenken (OpenAndroMaps-Karte, Messzeilen „Bildzeit ms“ Tag TsFrame; Median, p95) | `python3 tools/container/frames.py [--seconds 60] [--log <datei>]` |
| Kachel-Renderzeit OpenAndroMaps je Zoomstufe 12/14/16 (Debug-Probe mit `bench`, Messzeilen Tag TsBench) | `python3 tools/container/engines.py tiles [--lat 50.3356 --lon 6.9475]` |
| Speicher der App nach Speicherbereinigung (Java- + Native-Heap, Activities, offene `.map`-Dateien) | `python3 tools/container/engines.py memory` |
| Kartenwechsel ohne Leck (abwechselnd per Einstellungen; Exit 1 bei mehr als einer Activity, mehr offenen `.map` als Teilen in `files/oam` oder Heap-Zuwachs gegen den ersten Besuch derselben Karte; `--count` größer als die Zahl der Karten) | `python3 tools/container/engines.py switch [--count 10] [--maps eifel OpenAndroMaps] [--parts N]` |
| Track-Bild OpenAndroMaps gegen MapLibre (Messzeilen „Referenz“ Tag TsImage nach `adb shell setprop log.tag.TsImage DEBUG`; Deckung an Start, Mitte, Ziel) | `python3 tools/container/image_check.py <oam.png> <maplibre.png> --log <logcat>` |
| Mapsforge-Probe (nur Debug): nackte Kartenansicht mit einer `.map` aus `Android/data/<paket>/files/oam/` | `adb shell am start -n de.ctreitges.locuscraft/.debug.MapsforgeProbeActivity --es map <datei>.map` |
| Mutationstest, auch einzeln | `python3 tools/container/mutate.py <mutationen.tsv> --test "<befehl>" [--only <name>]` |

Reihenfolge für Fotos: erst alle Review-Fixes, dann die End-APK per `adb install -r` installieren, dann `snap.py`,
zuletzt `photos_check.py` — ein Foto aus einer früheren APK zählt nicht als Nachweis.

## 7. Öffentliches Repo
`python3 tools/public_export.py <leerer-ordner>` schreibt den letzten Commit ohne die Pfade aus `tools/public_exclude.txt`.
`tools/test_public_export.py` prüft das Ergebnis in der CI (immer den letzten Commit, also erst committen, dann testen):
keine Adressen, Rechnerpfade oder Zugangsdaten, und jeder neue Ordner, jedes neue Bild und jede neue Binärdatei muss dort in
der Positivliste stehen.
