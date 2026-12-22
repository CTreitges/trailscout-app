"""Kaltstart messen: Zeit vom Start der App bis die Linien der gespeicherten Tracks auf der Karte gesetzt sind.

  python3 tools/container/startup.py [--runs 3] [--timeout 60]

Je Lauf: App beenden, Logcat leeren, App starten, auf die Messzeile „Neu-Lesen: …“ (Tag MapOverlays, nur Debug-Build)
warten. Zeit = Zeitstempel der Messzeile minus Zeitstempel der Start-Zeile des Systems (beide Gerätezeit aus Logcat).
Gibt je Lauf die Zeit und am Ende den Median aus; Exit 1, wenn ein Lauf die Messzeile nicht liefert.
"""
import argparse
import re
import statistics
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import PACKAGE, adb  # noqa: E402

ACTIVITY = f"{PACKAGE}/.MainActivity"
STAMP = re.compile(r"^\s*(\d+\.\d+)\s")


def elapsed(log: str) -> tuple[float, str] | None:
    """Sekunden zwischen der Start-Zeile der App und der ersten Messzeile danach, dazu die Messzeile; None = fehlt noch."""
    start = None
    for line in log.splitlines():
        stamp = STAMP.match(line)
        if not stamp:
            continue
        if "ActivityTaskManager" in line and "START u0" in line and ACTIVITY in line:
            start = float(stamp.group(1))
        elif start is not None and "MapOverlays" in line and "Neu-Lesen:" in line:
            return float(stamp.group(1)) - start, line[line.index("Neu-Lesen:"):].strip()
    return None


def measure(timeout: float) -> tuple[float, str] | None:
    adb("shell", "am", "force-stop", PACKAGE)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", ACTIVITY)
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        hit = elapsed(adb("logcat", "-d", "-v", "epoch", "-s", "ActivityTaskManager:I", "MapOverlays:I"))
        if hit:
            return hit
        time.sleep(0.5)
    return None


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--runs", type=int, default=3)
    ap.add_argument("--timeout", type=float, default=60.0)
    args = ap.parse_args(argv)
    if args.runs < 1:
        ap.error("--runs muss mindestens 1 sein")
    times = []
    for run in range(1, args.runs + 1):
        hit = measure(args.timeout)
        if hit is None:
            print(f"Lauf {run}: keine Messzeile nach {args.timeout:.0f} s", file=sys.stderr)
            return 1
        times.append(hit[0])
        print(f"Lauf {run}: {hit[0]:.2f} s — {hit[1]}")
    print(f"Median: {statistics.median(times):.2f} s aus {len(times)} Läufen")
    return 0


if __name__ == "__main__":
    sys.exit(main())
