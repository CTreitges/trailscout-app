"""Prüft, ob Container-Fotos aus der zuletzt installierten APK stammen (Foto-Kriterium „finale APK“).

  python3 tools/container/photos_check.py <foto.png> [...]      gegen die installierte APK
  python3 tools/container/photos_check.py --apk-sha <sha> <foto.png> [...]

Exit 1 mit Dateiliste, wenn ein Foto im Manifest fehlt oder aus einer anderen APK stammt (Vorfall Usability 02.12.:
Nachher-Foto aus der APK vor den Review-Fixes). Fotos deshalb erst nach dem letzten Review-Fix aufnehmen.
"""
import argparse
import hashlib
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import common  # noqa: E402


def read_manifest(manifest: Path) -> dict[str, tuple[str, str]]:
    """Foto-Name → (APK-sha256, Foto-sha256) aus Zeilen „foto, APK, Foto, Zeit“."""
    if not manifest.exists():
        return {}
    entries = {}
    for line in manifest.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) >= 4:
            entries[parts[0]] = (parts[1], parts[2])
    return entries


def stale_photos(photos: list[Path], apk_sha: str, manifest: Path) -> list[str]:
    entries = read_manifest(manifest)
    problems = []
    for photo in photos:
        entry = entries.get(photo.name)
        if entry is None:
            problems.append(f"{photo.name}: nicht im Manifest (nicht mit snap.py aufgenommen)")
        elif entry[0] != apk_sha:
            problems.append(f"{photo.name}: APK {entry[0][:12]}, installiert {apk_sha[:12]}")
        elif entry[1] != hashlib.sha256(photo.read_bytes()).hexdigest():
            problems.append(f"{photo.name}: Datei nach der Aufnahme verändert")
    return problems


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("photos", nargs="+", type=Path)
    ap.add_argument("--apk-sha")
    ap.add_argument("--manifest", type=Path, default=common.MANIFEST)
    args = ap.parse_args(argv)
    apk_sha = args.apk_sha or common.installed_apk_sha256()
    problems = stale_photos(args.photos, apk_sha, args.manifest)
    for problem in problems:
        print(f"VERALTET {problem}")
    if problems:
        return 1
    print(f"{len(args.photos)} Fotos aus APK {apk_sha[:12]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
