"""Kartenmotoren messen (Goal 2026-12-08-trailscout-mapsforge, E3): Kachel-Renderzeit, Speicher, Kartenwechsel.

  python3 tools/container/engines.py tiles [--lat 50.3356 --lon 6.9475] [--timeout 300]
  python3 tools/container/engines.py memory
  python3 tools/container/engines.py switch [--count 10] [--maps eifel OpenAndroMaps]

tiles   startet die Mapsforge-Probe mit `bench` (nur Debug-Build) und liest die Messzeilen „Kachel z…“ (Tag TsBench).
memory  löst eine Speicherbereinigung aus (SIGUSR1 an die App), liest `dumpsys meminfo`: Java- und Native-Heap,
        lebende Activities, offene `.map`-Dateien der App.
switch  wechselt per Einstellungen abwechselnd zwischen den Karten (je „Einstellungen“ → Karte → „Zur Karte“) und
        vergleicht den Speicher nach dem letzten Wechsel mit dem ersten auf dieselbe Karte. Leck = Activities > 1, mehr `.map`-Handles
        als Teile oder Heap-Zuwachs über --grow-mb.
Exit 1, wenn eine Messung fehlt oder ein Leck erkannt ist.
"""
import argparse
import re
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import PACKAGE, adb, adb_cmd  # noqa: E402

PROBE = f"{PACKAGE}/.debug.MapsforgeProbeActivity"
TILE_LINE = re.compile(r"Kachel z(\d+): n=(\d+), Median (\d+) ms, p95 (\d+) ms")


def parse_tiles(log: str) -> dict[int, tuple[int, int, int]]:
    """Zoom → (Zahl der Kacheln, Median ms, p95 ms) aus den Messzeilen der Probe."""
    result = {}
    for line in log.splitlines():
        m = TILE_LINE.search(line)
        if m:
            result[int(m.group(1))] = (int(m.group(2)), int(m.group(3)), int(m.group(4)))
    return result


def parse_meminfo(text: str) -> dict[str, int]:
    """Java Heap und Native Heap (KB, aus „App Summary“) und Activities (aus „Objects“)."""
    values = {}
    for key, pattern in (
        ("java_kb", r"^\s*Java Heap:\s+(\d+)"),
        ("native_kb", r"^\s*Native Heap:\s+(\d+)"),
        ("activities", r"Activities:\s+(\d+)"),
    ):
        m = re.search(pattern, text, re.MULTILINE)
        if m:
            values[key] = int(m.group(1))
    return values


def map_handles(fd_listing: str) -> int:
    """Zahl der offenen Dateien auf `.map` in einer `ls -l /proc/<pid>/fd`-Ausgabe."""
    return sum(1 for line in fd_listing.splitlines() if line.rstrip().endswith(".map"))


def pid() -> str:
    # pidof endet ohne Treffer mit 1, adb gibt das weiter: nicht als Absturz, sondern als Meldung.
    found = subprocess.run(adb_cmd("shell", "pidof", PACKAGE), capture_output=True, text=True).stdout.split()
    if not found:
        raise SystemExit(f"{PACKAGE} läuft nicht")
    return found[0]


def oam_parts() -> int:
    """Zahl der importierten OpenAndroMaps-Teile (`.map` im App-Ordner files/oam); ohne Ordner 0."""
    found = subprocess.run(adb_cmd("shell", "run-as", PACKAGE, "ls", "files/oam"), capture_output=True, text=True)
    if found.returncode != 0:
        if "No such file" in found.stderr + found.stdout:  # noch kein Teil importiert
            return 0
        raise SystemExit(f"files/oam nicht lesbar: {(found.stderr or found.stdout).strip()}")
    return sum(1 for name in found.stdout.split() if name.endswith(".map"))


def memory() -> dict[str, int]:
    """Speicher nach einer Speicherbereinigung: Heap in MB (Java + Native), Activities, `.map`-Handles."""
    p = pid()
    # Shell ohne Root: Signal und Dateiliste als die App selbst (Debug-Build, run-as).
    adb("shell", "run-as", PACKAGE, "kill", "-10", p)  # ART: SIGUSR1 = Speicherbereinigung
    time.sleep(3)
    info = parse_meminfo(adb("shell", "dumpsys", "meminfo", PACKAGE))
    if "java_kb" not in info or "native_kb" not in info:
        raise SystemExit("dumpsys meminfo ohne App Summary")
    info["heap_mb"] = round((info["java_kb"] + info["native_kb"]) / 1024)
    info["map_handles"] = map_handles(adb("shell", "run-as", PACKAGE, "ls", "-l", f"/proc/{p}/fd"))
    return info


def show(label: str, info: dict[str, int]) -> None:
    print(f"{label}: Heap {info['heap_mb']} MB (Java {round(info['java_kb'] / 1024)}, Native {round(info['native_kb'] / 1024)}), "
          f"Activities {info.get('activities', '?')}, .map-Handles {info['map_handles']}")


def cmd_tiles(args: argparse.Namespace) -> int:
    adb("shell", "am", "force-stop", PACKAGE)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", PROBE, "--ez", "bench", "true", "--ef", "lat", str(args.lat), "--ef", "lon", str(args.lon))
    deadline = time.monotonic() + args.timeout
    log = ""
    while time.monotonic() < deadline:
        log = adb("logcat", "-d", "-s", "TsBench:I")
        if "Kachel fertig" in log or "Kachel Fehler" in log:
            break
        time.sleep(2)
    adb("shell", "am", "force-stop", PACKAGE)
    for line in log.splitlines():
        if "TsBench" in line:
            print(line.split("TsBench", 1)[1].lstrip(": ").strip())
    tiles = parse_tiles(log)
    if "Kachel fertig" not in log or "Kachel Fehler" in log or not tiles:
        print("FEHLER: Messung unvollständig (Debug-Build? OpenAndroMaps-Teile importiert?)")
        return 1
    zooms = sorted(tiles)
    print(f"Kachel z{'/z'.join(map(str, zooms))} Median {'/'.join(str(tiles[z][1]) for z in zooms)} ms")
    return 0


def cmd_memory(_: argparse.Namespace) -> int:
    show("Speicher", memory())
    return 0


def switch_to(name: str) -> None:
    import ui  # noqa: PLC0415 — nur hier gebraucht (uiautomator)
    for label, wait in (("Einstellungen", 3), (name, 10), ("Zur Karte", 6)):
        if ui.main(["tap", label]) != 0:
            raise SystemExit(f"„{label}“ nicht gefunden")
        time.sleep(wait)


def cmd_switch(args: argparse.Namespace) -> int:
    firsts: dict[str, tuple[int, dict[str, int]]] = {}
    last: dict[str, int] = {}
    name = ""
    for i in range(args.count):
        name = args.maps[i % len(args.maps)]
        switch_to(name)
        last = memory()
        show(f"Wechsel {i + 1} → {name}", last)
        firsts.setdefault(name, (i + 1, last))
    # Vergleich mit dem ersten Wechsel auf dieselbe Karte (der andere Motor braucht anders viel Speicher).
    first_no, first = firsts[name]
    grow = last["heap_mb"] - first["heap_mb"]
    leaks = []
    if last.get("activities", 1) > 1:
        leaks.append(f"{last['activities']} Activities")
    parts = oam_parts() if args.parts is None else args.parts
    if last["map_handles"] > parts:
        leaks.append(f"{last['map_handles']} .map-Handles bei {parts} Teilen")
    if grow > args.grow_mb:
        leaks.append(f"Heap +{grow} MB")
    print(f"{args.count} Wechsel: Heap {name} nach {first_no}. {first['heap_mb']} MB, nach {args.count}. {last['heap_mb']} MB "
          f"({grow:+d} MB), " + ("Leck: " + ", ".join(leaks) if leaks else "ohne Leck"))
    return 1 if leaks else 0


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    t = sub.add_parser("tiles")
    t.add_argument("--lat", type=float, default=50.3356)
    t.add_argument("--lon", type=float, default=6.9475)
    t.add_argument("--timeout", type=float, default=300.0)
    sub.add_parser("memory")
    s = sub.add_parser("switch")
    s.add_argument("--count", type=int, default=10)
    s.add_argument("--maps", nargs="+", default=["eifel", "OpenAndroMaps"])
    s.add_argument("--parts", type=int, default=None,
                   help="Zahl der OAM-Teile (Standard: .map in files/oam): mehr offene .map-Dateien = Leck")
    s.add_argument("--grow-mb", type=int, default=20)
    args = ap.parse_args(argv)
    if args.cmd == "switch" and args.count <= len(args.maps):
        # Der letzte Wechsel muss eine Karte zum zweiten Mal zeigen, sonst vergleicht er sich mit sich selbst.
        ap.error(f"--count muss größer sein als die Zahl der Karten ({len(args.maps)})")
    return {"tiles": cmd_tiles, "memory": cmd_memory, "switch": cmd_switch}[args.cmd](args)


if __name__ == "__main__":
    sys.exit(main())
