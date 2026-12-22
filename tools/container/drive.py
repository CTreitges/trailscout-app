"""Mock-GPS im Container über den Test-Provider „gps“: eine Routendatei abfahren oder einen Punkt halten.

  python3 tools/container/drive.py route <datei> [--loop] [--interval 1.0]   Zeilen „lat,lon“, 1 Punkt je Intervall
  python3 tools/container/drive.py point <lat> <lon> [--accuracy 8]           einen Punkt einmal setzen (Genauigkeit in m)
  python3 tools/container/drive.py stop                                       Test-Provider entfernen

Läuft im Vordergrund (für eine Hintergrund-Fahrt per `&` starten und die PID notieren); `preflight.py` meldet
laufende Fahrten, damit keine alte Schleife den Standort festhält.
"""
import argparse
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import adb  # noqa: E402


def setup_provider() -> None:
    adb("shell", "appops", "set", "com.android.shell", "android:mock_location", "allow")
    try:
        adb("shell", "cmd", "location", "providers", "add-test-provider", "gps",
            "--supportsBearing", "--supportsAltitude", "--supportsSpeed")
    except subprocess.CalledProcessError:  # Provider existiert schon
        pass
    adb("shell", "cmd", "location", "providers", "set-test-provider-enabled", "gps", "true")


def set_location(lat: float, lon: float, accuracy: float = 8) -> None:
    adb("shell", "cmd", "location", "providers", "set-test-provider-location", "gps",
        "--location", f"{lat},{lon}", "--accuracy", f"{accuracy:g}")


def read_route(path: Path) -> list[tuple[float, float]]:
    points = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        lat, lon = line.split(",")[:2]
        points.append((float(lat), float(lon)))
    if not points:
        raise SystemExit(f"keine Punkte in {path}")
    return points


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="mode", required=True)
    route = sub.add_parser("route")
    route.add_argument("file", type=Path)
    route.add_argument("--loop", action="store_true")
    route.add_argument("--interval", type=float, default=1.0)
    point = sub.add_parser("point")
    point.add_argument("lat", type=float)
    point.add_argument("lon", type=float)
    point.add_argument("--accuracy", type=float, default=8, help="Genauigkeit in Metern (Radius des Genauigkeitskreises)")
    sub.add_parser("stop")
    args = ap.parse_args(argv)
    if args.mode == "stop":
        adb("shell", "cmd", "location", "providers", "remove-test-provider", "gps")
        print("Test-Provider entfernt")
        return 0
    setup_provider()
    if args.mode == "point":
        set_location(args.lat, args.lon, args.accuracy)
        print(f"Standort {args.lat},{args.lon} ± {args.accuracy:g} m")
        return 0
    points = read_route(args.file)
    while True:
        for n, (lat, lon) in enumerate(points, 1):
            started = time.monotonic()
            set_location(lat, lon)
            print(f"{n} {lat},{lon}", flush=True)
            time.sleep(max(0.0, args.interval - (time.monotonic() - started)))
        if not args.loop:
            print(f"fertig: {len(points)} Punkte")
            return 0


if __name__ == "__main__":
    sys.exit(main())
