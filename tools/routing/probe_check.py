"""Prüft die Proberouten (J2): Anzahl Routen, Trackpunkte, Abbiege-Hinweise, Rechenzeit.

Aufruf: python3 probe_check.py [ROUTENORDNER]  (Standard: routes/ neben diesem Skript)
Exit 0 nur bei 2 Routen mit je >= 50 Trackpunkten und >= 3 Abbiege-Hinweisen.
"""
import json
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

NS = {"g": "http://www.topografix.com/GPX/1/1"}
MIN_POINTS = 50
MIN_HINTS = 3
EXPECTED_ROUTES = 2


def count(gpx: Path) -> tuple[int, int]:
    """Trackpunkte und Abbiege-Hinweise (rtept mit <turn>) einer GPX-Datei."""
    root = ET.parse(gpx).getroot()
    points = len(root.findall(".//g:trkpt", NS))
    hints = sum(1 for p in root.findall(".//g:rtept", NS)
                if p.find("g:extensions/g:turn", NS) is not None)
    return points, hints


def check(folder: Path) -> tuple[bool, str]:
    timing = json.loads((folder / "timing.json").read_text(encoding="utf-8"))
    names = sorted(timing)
    stats = {n: count(folder / f"{n}.gpx") for n in names}
    ok = (len(names) == EXPECTED_ROUTES
          and all(p >= MIN_POINTS and h >= MIN_HINTS for p, h in stats.values()))
    detail = " ".join(f"{n}={stats[n][0]}pt/{stats[n][1]}vh/{timing[n]['time_ms']}ms" for n in names)
    total_ms = sum(timing[n]["time_ms"] for n in names)
    line = (f"routes {len(names)}, trackpoints ≥ {MIN_POINTS} each: {all(s[0] >= MIN_POINTS for s in stats.values())}, "
            f"voicehints ≥ {MIN_HINTS} each: {all(s[1] >= MIN_HINTS for s in stats.values())}, "
            f"time_ms {total_ms} ({detail}) -> {'OK' if ok else 'FEHLER'}")
    return ok, line


if __name__ == "__main__":
    folder = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parent / "routes"
    ok, line = check(folder)
    print(line)
    sys.exit(0 if ok else 1)
