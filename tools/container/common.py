"""Gemeinsame Helfer der Container-Werkzeuge (Redroid auf 127.0.0.1:5555).

adb-Pfad und Gerät kommen aus der Umgebung, damit die Tests ein gefälschtes adb einsetzen können:
TS_ADB (Standard /usr/bin/adb — ~/.local/bin/adb ist ein x86-Binary) und TS_SERIAL (Standard 127.0.0.1:5555).
"""
import os
import subprocess
from pathlib import Path

PACKAGE = "de.ctreitges.locuscraft"
REPO = Path(__file__).resolve().parents[2]
SCREENS = REPO / "research" / "screens"
MANIFEST = SCREENS / "manifest.tsv"


def adb_cmd(*args: str) -> list[str]:
    return [os.environ.get("TS_ADB", "/usr/bin/adb"), "-s", os.environ.get("TS_SERIAL", "127.0.0.1:5555"), *args]


def adb(*args: str, binary: bool = False) -> str | bytes:
    """adb-Aufruf; Fehler → CalledProcessError mit stderr."""
    out = subprocess.run(adb_cmd(*args), check=True, capture_output=True).stdout
    return out if binary else out.decode("utf-8", "replace")


def installed_apk_sha256() -> str:
    """sha256 der installierten App-APK (base.apk aus `pm path`)."""
    try:
        listing = adb("shell", "pm", "path", PACKAGE)
    except subprocess.CalledProcessError:  # `pm path` endet ohne Paket mit Exit 1
        listing = ""
    paths = [line.removeprefix("package:").strip() for line in listing.splitlines()]
    base = next((p for p in paths if p.endswith("base.apk")), paths[0] if paths else "")
    if not base:
        raise SystemExit(f"App {PACKAGE} ist nicht installiert")
    return adb("shell", "sha256sum", base).split()[0]
