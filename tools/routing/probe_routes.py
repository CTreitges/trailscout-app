"""Holt die zwei Proberouten vom lokalen BRouter-Server (nur 127.0.0.1) und misst die Rechenzeit.

Aufruf: python3 -I probe_routes.py [AUSGABEORDNER]
Schreibt <ordner>/hike.gpx, <ordner>/bike.gpx und <ordner>/timing.json.
"""
import json
import sys
import time
import urllib.request
from pathlib import Path

SERVER = "http://127.0.0.1:17777/brouter"
ROUTES = {
    # Nürburg (Ortsmitte) -> Hohe Acht (Gipfel), Wanderprofil aus dem BRouter-Release
    "hike": ("6.9524,50.3434|7.0115,50.3864", "hiking-mountain"),
    # Adenau (Markt) -> Daun, Radprofil trekking aus dem BRouter-Release
    "bike": ("6.9339,50.3838|6.8306,50.1975", "trekking"),
}


def fetch(lonlats: str, profile: str) -> tuple[bytes, int]:
    url = (f"{SERVER}?lonlats={lonlats}&profile={profile}"
           "&alternativeidx=0&format=gpx&timode=3")
    start = time.perf_counter()
    with urllib.request.urlopen(url, timeout=120) as resp:
        body = resp.read()
    return body, round((time.perf_counter() - start) * 1000)


def main() -> None:
    out = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).parent / "routes")
    out.mkdir(parents=True, exist_ok=True)
    timing = {}
    for name, (lonlats, profile) in ROUTES.items():
        body, ms = fetch(lonlats, profile)
        (out / f"{name}.gpx").write_bytes(body)
        timing[name] = {"profile": profile, "lonlats": lonlats, "time_ms": ms}
        print(f"{name}: {profile} {len(body)} Bytes in {ms} ms")
    (out / "timing.json").write_text(json.dumps(timing, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
