"""Prüft eine APK, bevor sie aufs Handy darf: Signatur, Paket, Fassung und ob sie auslesbar (debuggable) ist.

Benutzt von der CI (Job sign) und von fetch_apk.py, damit beide dasselbe prüfen (TS-SEC-04, TS-SEC-09).
Aufruf: python3 tools/apk_check.py <apk> --version-code N --commit SHA [--debug]
Braucht apksigner (build-tools) und apkanalyzer (cmdline-tools) aus dem Android-SDK: ANDROID_HOME, ANDROID_SDK_ROOT,
~/android-sdk oder der Windows-Standardordner. Beide sind Java-Programme, laufen also auch auf einem ARM-Server.
Exit 0 = alles passt, 1 = Abweichung oder Prüfung nicht möglich.
"""
import argparse
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "de.ctreitges.locuscraft"
# Nur mit diesem Zertifikat nimmt das Handy ein Update an, ohne dass die Daten verloren gehen (docs/setup.md §5).
CERT_SHA256 = "db7fe3b8309cc4afcb34e340a30cb02c4a9771ed2d69bdb6c33a6d1c39feca7f"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class CheckFailed(Exception):
    """Die Prüfung ist rot oder war nicht möglich; der Text nennt den Grund."""


def sdk_tool(name: str, folder: str) -> Path:
    """Neueste Fassung eines SDK-Werkzeugs; folder = Muster des Ordners im SDK, z. B. build-tools/*."""
    roots = [os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"),
             Path.home() / "android-sdk", Path.home() / "AppData/Local/Android/Sdk"]
    for root in (Path(r) for r in roots if r):
        # Windows zuerst .bat: die Datei ohne Endung ist dort, falls vorhanden, nicht ausführbar.
        for file in ([f"{name}.bat"] if os.name == "nt" else [name]):
            found = list(root.glob(f"{folder}/{file}"))
            if found:
                return max(found, key=lambda p: [int(n) for n in re.findall(r"\d+", str(p.relative_to(root)))])
    raise CheckFailed(f"{name} nicht gefunden. Android-SDK installieren oder ANDROID_HOME setzen.")


def run_tool(tool: Path, *args: str) -> str:
    try:
        done = subprocess.run([str(tool), *args], capture_output=True, text=True, encoding="utf-8", errors="replace")
    except OSError as e:
        raise CheckFailed(f"{tool.name} startet nicht: {e}") from e
    if done.returncode != 0:
        raise CheckFailed(f"{tool.name} lehnt die APK ab: {(done.stderr or done.stdout).strip()[:500]}")
    return done.stdout


def check_apk(apk: Path, version_code: int, commit: str, debug: bool = False) -> str:
    """Eine Zeile zum Ergebnis; CheckFailed bei jeder Abweichung. Zuerst die Signatur: erst danach zählt der Inhalt."""
    signature = run_tool(sdk_tool("apksigner", "build-tools/*"), "verify", "--print-certs", str(apk))
    certs = set(re.findall(r"certificate sha-256 digest:\s*([0-9a-f]{64})", signature.lower()))
    if certs != {CERT_SHA256}:
        raise CheckFailed(f"Fremde Signatur: {sorted(certs) or 'kein Zertifikat gemeldet'}, erwartet {CERT_SHA256}.")

    printed = run_tool(sdk_tool("apkanalyzer", "cmdline-tools/*/bin"), "manifest", "print", str(apk))
    try:
        manifest = ET.fromstring(printed)
    except ET.ParseError as e:
        raise CheckFailed(f"Manifest nicht lesbar: {e}") from e
    application = manifest.find("application")
    debuggable = application is not None and application.get(f"{ANDROID}debuggable") == "true"
    code, name = manifest.get(f"{ANDROID}versionCode"), manifest.get(f"{ANDROID}versionName") or ""

    errors = []
    if manifest.get("package") != PACKAGE:
        errors.append(f"Paket {manifest.get('package')}, erwartet {PACKAGE}")
    if code != str(version_code):
        errors.append(f"versionCode {code}, erwartet {version_code}")
    if not name.endswith(f"-{commit[:7]}"):
        errors.append(f"versionName {name} gehört nicht zu Commit {commit[:7]}")
    if debuggable and not debug:
        errors.append("Entwickler-Fassung (debuggable), Daten per USB auslesbar")
    if debug and not debuggable:
        errors.append("Endfassung statt der verlangten Entwickler-Fassung")
    if errors:
        raise CheckFailed("; ".join(errors) + ".")
    return f"{PACKAGE} {name} ({code}), {'Entwickler-Fassung' if debug else 'Endfassung'}, Signatur stimmt"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("apk", type=Path)
    parser.add_argument("--version-code", type=int, required=True, help="Laufnummer des Build-Laufs")
    parser.add_argument("--commit", required=True, help="Commit, aus dem gebaut wurde")
    parser.add_argument("--debug", action="store_true", help="Entwickler-Fassung für den Container erwarten")
    args = parser.parse_args(argv)
    try:
        print(f"ok: {check_apk(args.apk, args.version_code, args.commit, args.debug)}")
    except CheckFailed as e:
        print(f"Abgelehnt: {args.apk}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
