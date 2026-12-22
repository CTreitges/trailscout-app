"""Bildzeit beim Schwenken messen (Mapsforge, Mengentest O3): die Karte per Wischen hin und her schieben und die
Messzeilen „Bildzeit ms: …“ (ganzes Bild) und „Ebenen ms: …“ (davon eigene Ebenen; Tag TsFrame, nur Debug-Build,
je 20 Bilder eine Zeile) auswerten.

  python3 tools/container/frames.py [--seconds 60] [--log DATEI]

Die App muss mit der OpenAndroMaps-Karte im Vordergrund stehen. Wischt abwechselnd nach links/rechts/oben/unten
(der Ausschnitt kehrt zurück), liest Logcat dabei live mit und gibt je Messzeile Zahl der Bilder, Median, p95 und Maximum aus.
Exit 1, wenn keine Messzeile kam (falsche Karte, Release-Build).
"""
import argparse
import math
import re
import statistics
import subprocess
import sys
import tempfile
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import adb, adb_cmd  # noqa: E402

LINE = re.compile(r"TsFrame.*?(Bildzeit|Ebenen) ms: ([\d ]+)")

# Wischwege (x1, y1, x2, y2) auf einem 1080 × 2400-Bild, je Paar hin und zurück.
SWIPES = [
    (800, 1200, 280, 1200), (280, 1200, 800, 1200),
    (540, 1500, 540, 800), (540, 800, 540, 1500),
    (750, 1500, 330, 900), (330, 900, 750, 1500),
]


def parse(log: str, kind: str = "Bildzeit") -> list[int]:
    """Alle Zeiten (ms) der Messzeilen „<kind> ms: …“ (Bildzeit oder Ebenen), in Reihenfolge."""
    times: list[int] = []
    for line in log.splitlines():
        m = LINE.search(line)
        if m and m.group(1) == kind:
            times += [int(v) for v in m.group(2).split()]
    return times


def summary(times: list[int]) -> tuple[int, int, int]:
    """Median (ganzzahlig gerundet), p95 (nächster Rang) und Maximum in ms."""
    if not times:
        raise ValueError("keine Bildzeiten")
    ordered = sorted(times)
    p95 = ordered[max(0, math.ceil(0.95 * len(ordered)) - 1)]
    return round(statistics.median(ordered)), p95, ordered[-1]


def swipe_for(seconds: float, duration_ms: int = 700) -> int:
    """Wischt [seconds] lang; gibt die Zahl der Wischer zurück."""
    end = time.monotonic() + seconds
    n = 0
    while time.monotonic() < end:
        x1, y1, x2, y2 = SWIPES[n % len(SWIPES)]
        adb("shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(duration_ms))
        n += 1
    return n


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--seconds", type=float, default=60)
    ap.add_argument("--log", type=Path, help="Rohausgabe (Logcat-Zeilen TsFrame) zusätzlich ablegen")
    args = ap.parse_args(argv)
    # Live mitlesen statt danach `logcat -d`: im Container flutet lmkd den Log-Puffer („epoll_wait failed“, 08.12.),
    # dann sind die Zeilen beim Nachlesen schon verdrängt und `logcat -d` hängt.
    with tempfile.TemporaryFile() as out:
        reader = subprocess.Popen(adb_cmd("logcat", "-T", "1", "-s", "TsFrame:I"), stdout=out, stderr=subprocess.DEVNULL)
        try:
            swipes = swipe_for(args.seconds)
            time.sleep(2)  # letzte Bilder des letzten Wischers
        finally:
            reader.terminate()
            reader.wait(timeout=10)
        out.seek(0)
        log = out.read().decode("utf-8", "replace")
    if args.log:
        args.log.write_text(log, encoding="utf-8")
    times = parse(log)
    if not times:
        print("keine Messzeile „Bildzeit ms“ (OpenAndroMaps-Karte im Vordergrund? Debug-Build?)")
        return 1
    median, p95, worst = summary(times)
    print(f"Bildzeit: {len(times)} Bilder bei {swipes} Wischern, Median {median} ms, p95 {p95} ms, max {worst} ms")
    overlays = parse(log, "Ebenen")
    if overlays:
        median, p95, worst = summary(overlays)
        print(f"davon eigene Ebenen: Median {median} ms, p95 {p95} ms, max {worst} ms")
    return 0


if __name__ == "__main__":
    sys.exit(main())
