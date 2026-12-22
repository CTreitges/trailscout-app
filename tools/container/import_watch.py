"""Kartenimport im Container messen: Dauer und Speicherspitze im App-Ordner, bis die Zieldatei fertig da ist.

  python3 tools/container/import_watch.py <zieldatei> [--tap "<Text>"] [--dir files/oam] [--timeout 900]

Mit --tap tippt das Werkzeug selbst (z. B. den Dateinamen im Dateiwähler) und misst ab diesem Moment. Es liest jede
Sekunde `du -sk <dir>` der App (run-as) und endet, sobald `<dir>/<zieldatei>` existiert. Ausgabe:
„<zieldatei>: 63 s, Spitze 2514 MB (entpackt 2514 MB)“ — Spitze = größter Zuwachs des Ordners gegenüber dem Start,
entpackt = Größe der fertigen Datei. Exit 1 bei Zeitüberschreitung.
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import ui  # noqa: E402
from common import PACKAGE, adb  # noqa: E402

MB = 1_000_000


def parse_du_kb(output: str) -> int:
    """Erste Zahl aus `du -sk` (KiB); 0, wenn der Ordner noch fehlt."""
    for line in output.splitlines():
        first = line.split()[0] if line.split() else ""
        if first.isdigit():
            return int(first)
    return 0


def folder_kb(folder: str) -> int:
    return parse_du_kb(adb("shell", "run-as", PACKAGE, "du", "-sk", folder, "2>/dev/null", "||", "true"))


def file_bytes(path: str) -> int | None:
    """Größe der Datei in der App oder None, wenn es sie (noch) nicht gibt."""
    out = adb("shell", "run-as", PACKAGE, "stat", "-c", "%s", path, "2>/dev/null", "||", "true").strip()
    return int(out) if out.isdigit() else None


def summary(name: str, seconds: float, peak_kb: int, start_kb: int, final_bytes: int) -> str:
    peak_mb = round((peak_kb - start_kb) * 1024 / MB)
    return f"{name}: {round(seconds)} s, Spitze {peak_mb} MB (entpackt {round(final_bytes / MB)} MB)"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("target")
    ap.add_argument("--tap")
    ap.add_argument("--dir", default="files/oam")
    ap.add_argument("--timeout", type=float, default=900.0)
    args = ap.parse_args(argv)
    path = f"{args.dir}/{args.target}"
    start_kb = folder_kb(args.dir)
    old = file_bytes(path)
    if old is not None:
        ap.error(f"{path} gibt es schon ({old} Bytes) — erst löschen, sonst misst das nichts")
    if args.tap and ui.main(["tap", args.tap]) != 0:
        return 1
    start = time.monotonic()
    peak_kb = start_kb
    while time.monotonic() - start < args.timeout:
        peak_kb = max(peak_kb, folder_kb(args.dir))
        size = file_bytes(path)
        if size is not None:
            peak_kb = max(peak_kb, folder_kb(args.dir))
            print(summary(args.target, time.monotonic() - start, peak_kb, start_kb, size))
            return 0
        time.sleep(1.0)
    print(f"{args.target}: nach {args.timeout:.0f} s nicht fertig", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
