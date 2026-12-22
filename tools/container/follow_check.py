"""Folgen und Drehen auf der OpenAndroMaps-Karte messen (Mapsforge Teil 4, L2): eine gerade Mock-GPS-Fahrt, danach
eine Wischgeste.

  python3 tools/container/follow_check.py [--lat 50.33 --lon 6.94] [--course 60] [--step 30] [--points 12]
                                          [--settle 2.5] [--log DATEI]

Die App muss mit der OpenAndroMaps-Karte im Vordergrund stehen, „Folgen“ an und Drehmodus „Fahrtrichtung“ (Debug-Build:
Messzeilen „Kamera …“ mit Tag TsFollow, sobald die Karte nach einer Position ruht — die App schreibt sie nur auf
Anforderung, das Werkzeug schaltet sie mit `setprop log.tag.TsFollow VERBOSE` ein).

- Folgen: Abstand zwischen gesetzter Position und Kartenmitte in Bildpunkten, größter Wert über alle Positionen.
- Drehen: Abweichung der Kartendrehung vom Kurs der Fahrt in Grad, größter Wert über die letzten drei Positionen.
  Davor schwingt der Tiefpass der App ein (CourseTracker.ALPHA 0,45 je Position, für beide Kartenmotoren gleich): Nach
  einer Kehrtwende liegt die Karte neun Positionen lang mehr als 1° neben dem Kurs. Den Verlauf zeigt die Ausgabe.
- Geste: nach einem Wischer mit einem Finger darf die nächste Position die Karte nicht mehr holen.

Ausgabe: Zeile „L2 Folgen: Abweichung … px (≤ 8), Drehen: Abweichung …° (≤ 3), Geste beendet Folgen: ja|nein“;
Exit 1, wenn eine Grenze verfehlt ist oder Messzeilen fehlen.
"""
import argparse
import math
import re
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import adb, adb_cmd  # noqa: E402
from drive import set_location, setup_provider  # noqa: E402

LINE = re.compile(
    r"TsFollow.*?Kamera (-?[\d.]+) (-?[\d.]+) zoom (\d+) welt (\d+) peilung ([\d.]+) folgen (true|false) modus (\w+)"
)
EARTH_RADIUS_M = 6_371_008.8
MAX_FOLLOW_PX = 8
MAX_TURN_DEG = 3.0
TURN_TAIL = 3  # so viele Positionen am Ende der Fahrt zählen fürs Drehen (davor schwingt der Tiefpass ein)
SWIPE = (540, 1500, 540, 900, 400)  # ein Finger, 600 Bildpunkte nach oben


@dataclass(frozen=True)
class Camera:
    """Eine Messzeile: Kartenmitte, Weltbreite in Bildpunkten, Drehung (Peilung), Folgen an?"""
    lat: float
    lon: float
    world_px: int
    bearing: float
    following: bool
    mode: str


def parse(log: str) -> list[Camera]:
    """Alle Messzeilen „Kamera …“ in Reihenfolge."""
    cameras = []
    for line in log.splitlines():
        m = LINE.search(line)
        if m:
            cameras.append(Camera(float(m[1]), float(m[2]), int(m[4]), float(m[5]), m[6] == "true", m[7]))
    return cameras


def world_xy(lat: float, lon: float, world_px: float) -> tuple[float, float]:
    """Web-Mercator: Bildpunkt (x, y) einer Stelle in einer Welt der Breite [world_px]."""
    s = math.sin(math.radians(lat))
    return (lon + 180.0) / 360.0 * world_px, (0.5 - math.log((1 + s) / (1 - s)) / (4 * math.pi)) * world_px


def distance_px(camera: Camera, lat: float, lon: float) -> float:
    """Abstand der Stelle von der Kartenmitte in Bildpunkten."""
    cx, cy = world_xy(camera.lat, camera.lon, camera.world_px)
    x, y = world_xy(lat, lon, camera.world_px)
    return math.hypot(x - cx, y - cy)


def destination(lat: float, lon: float, course: float, meters: float) -> tuple[float, float]:
    """Stelle [meters] weiter in Richtung [course] (Grad, 0 = Norden) auf der Kugel."""
    d = meters / EARTH_RADIUS_M
    la, lo, c = math.radians(lat), math.radians(lon), math.radians(course)
    la2 = math.asin(math.sin(la) * math.cos(d) + math.cos(la) * math.sin(d) * math.cos(c))
    lo2 = lo + math.atan2(math.sin(c) * math.sin(d) * math.cos(la), math.cos(d) - math.sin(la) * math.sin(la2))
    return math.degrees(la2), math.degrees(lo2)


def bearing(a: tuple[float, float], b: tuple[float, float]) -> float:
    """Anfangskurs von [a] nach [b] in Grad (0 … 360)."""
    la1, la2 = math.radians(a[0]), math.radians(b[0])
    dlo = math.radians(b[1] - a[1])
    y = math.sin(dlo) * math.cos(la2)
    x = math.cos(la1) * math.sin(la2) - math.sin(la1) * math.cos(la2) * math.cos(dlo)
    return math.degrees(math.atan2(y, x)) % 360.0


def angle_diff(a: float, b: float) -> float:
    """Kleinster Winkel zwischen zwei Richtungen, als Betrag."""
    return abs((b - a + 180.0) % 360.0 - 180.0)


def straight(lat: float, lon: float, course: float, step_m: float, count: int) -> list[tuple[float, float]]:
    """[count] Positionen auf einer Geraden, je [step_m] auseinander (auf 7 Stellen wie das Mock-GPS sie setzt)."""
    points = [(lat, lon)]
    for _ in range(count - 1):
        la, lo = destination(*points[-1], course, step_m)
        points.append((round(la, 7), round(lo, 7)))
    return points


def run_up(lat: float, lon: float, course: float, step_m: float) -> tuple[float, float]:
    """
    Anlauf-Position [step_m] vor dem Start auf derselben Geraden: Steht die Karte schon auf dem Start, bewegt die
    erste Position sie nicht, und die App schreibt keine Messzeile (erster Lauf 08.12.).
    """
    la, lo = destination(lat, lon, (course + 180.0) % 360.0, step_m)
    return round(la, 7), round(lo, 7)


def evaluate(points: list[tuple[float, float]], cameras: list[Camera | None]) -> tuple[float, float]:
    """
    Größte Abweichung beim Folgen (Bildpunkte, alle Positionen) und beim Drehen (Grad, die letzten [TURN_TAIL]
    Positionen: Kurs des letzten Wegstücks gegen die Kartendrehung). Fehlt eine Messzeile oder folgt die Karte nicht
    → ValueError.
    """
    if len(points) < TURN_TAIL + 2 or len(points) != len(cameras):
        raise ValueError(f"mindestens {TURN_TAIL + 2} Positionen mit je einer Messung")
    follow = turn = 0.0
    for i, (point, camera) in enumerate(zip(points, cameras)):
        if camera is None:
            raise ValueError(f"keine Messzeile nach Position {i + 1}")
        if not camera.following:
            raise ValueError(f"Karte folgt nicht (Position {i + 1}) — „Folgen“ einschalten")
        follow = max(follow, distance_px(camera, *point))
        if i >= len(points) - TURN_TAIL:
            turn = max(turn, angle_diff(camera.bearing, bearing(points[i - 1], point)))
    return follow, turn


def gesture_ends_following(after_swipe: Camera | None, point: tuple[float, float]) -> bool:
    """Nach dem Wischer und einer neuen Position: Folgen ist aus und die Karte steht nicht auf der Position."""
    return after_swipe is not None and not after_swipe.following and distance_px(after_swipe, *point) > MAX_FOLLOW_PX


def verdict(follow_px: float, turn_deg: float, gesture: bool) -> tuple[str, bool]:
    """Ergebniszeile und ob alle Grenzen eingehalten sind (Bildpunkte aufgerundet: 8,2 zählt als 9)."""
    px = math.ceil(follow_px - 1e-9)
    line = (f"L2 Folgen: Abweichung {px} px (≤ {MAX_FOLLOW_PX}), Drehen: Abweichung {turn_deg:.1f}° (≤ {MAX_TURN_DEG:g}), "
            f"Geste beendet Folgen: {'ja' if gesture else 'nein'}")
    return line, px <= MAX_FOLLOW_PX and round(turn_deg, 1) <= MAX_TURN_DEG and gesture


def enable_log() -> None:
    """Messzeilen der App einschalten (MapsforgeLocation.measuring: Log.isLoggable; gilt bis zum Neustart des Geräts)."""
    adb("shell", "setprop", "log.tag.TsFollow", "VERBOSE")


class LogReader:
    """Liest Logcat (Tag TsFollow) live mit — `logcat -d` hängt im Container, wenn lmkd den Puffer flutet."""

    def __enter__(self):
        self.out = tempfile.NamedTemporaryFile()
        self.reader = subprocess.Popen(adb_cmd("logcat", "-T", "1", "-s", "TsFollow:I"), stdout=self.out, stderr=subprocess.DEVNULL)
        time.sleep(1)  # Logcat hängt sich an
        return self

    def __exit__(self, *exc):
        self.reader.terminate()
        self.reader.wait(timeout=10)
        self.out.close()

    def text(self) -> str:
        return Path(self.out.name).read_text(encoding="utf-8", errors="replace")

    def cameras(self) -> list[Camera]:
        return parse(self.text())


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--lat", type=float, default=50.3300)
    ap.add_argument("--lon", type=float, default=6.9400)
    ap.add_argument("--course", type=float, default=60.0, help="Kurs der Fahrt in Grad")
    ap.add_argument("--step", type=float, default=30.0, help="Abstand der Positionen in Metern")
    ap.add_argument("--points", type=int, default=12, help="Positionen der Fahrt (Drehen zählt an den letzten drei)")
    ap.add_argument("--settle", type=float, default=2.5, help="Sekunden je Position, bis die Karte ruht")
    ap.add_argument("--log", type=Path, help="Rohausgabe (Logcat-Zeilen TsFollow und Messwerte) zusätzlich ablegen")
    args = ap.parse_args(argv)
    points = straight(args.lat, args.lon, args.course, args.step, args.points + 1)
    drive, after = points[:-1], points[-1]
    setup_provider()
    enable_log()
    report = []
    with LogReader() as log:
        set_location(*run_up(args.lat, args.lon, args.course, args.step))
        time.sleep(args.settle)
        cameras: list[Camera | None] = []
        for n, (lat, lon) in enumerate(drive, 1):
            seen = len(log.cameras())
            set_location(lat, lon)
            time.sleep(args.settle)
            new = log.cameras()[seen:]
            cameras.append(new[-1] if new else None)
            report.append(f"{n} {lat},{lon} → {new[-1] if new else 'keine Messzeile'}")
        adb("shell", "input", "swipe", *[str(v) for v in SWIPE])
        time.sleep(args.settle)
        seen = len(log.cameras())
        set_location(*after)
        time.sleep(args.settle)
        new = log.cameras()[seen:]
        swiped = new[-1] if new else None
        report.append(f"nach Wischer {after[0]},{after[1]} → {swiped or 'keine Messzeile'}")
        raw = log.text()
    if args.log:
        args.log.write_text("\n".join(report) + "\n\n" + raw, encoding="utf-8")
    try:
        follow_px, turn_deg = evaluate(drive, cameras)
    except ValueError as e:
        print("\n".join(report))
        print(f"Messung nicht möglich: {e}")
        return 1
    line, ok = verdict(follow_px, turn_deg, gesture_ends_following(swiped, after))
    print(f"Fahrt: {len(drive)} Positionen je {args.step:g} m, Kurs {args.course:g}°, Zoomstufe-Welt {cameras[-1].world_px} px, "
          f"Folgen {follow_px:.2f} px, Drehen {turn_deg:.2f}° (letzte {TURN_TAIL} Positionen)")
    print("Kartendrehung je Position: " + " ".join(f"{c.bearing:.1f}" for c in cameras))
    print(line)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
