"""Container-Foto mit Herkunft: research/screens/<prefix>-<name>.png + Zeile in research/screens/manifest.tsv.

  python3 tools/container/snap.py <prefix> <name> [--small DIR]

Das Manifest hält je Foto den sha256 der installierten APK; `photos_check.py` prüft damit, ob ein Foto aus der
zuletzt installierten APK stammt. --small legt eine verkleinerte Kopie (≤ 540 px breit) zum Lesen im Gespräch ab
(braucht Pillow; ohne Pillow nur ein Hinweis).
"""
import argparse
import hashlib
import sys
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import common  # noqa: E402

PNG_MAGIC = b"\x89PNG\r\n\x1a\n"


def record(photo: Path, apk_sha: str, manifest: Path) -> None:
    """Manifest-Zeile „foto, APK-sha256, Foto-sha256, Zeit“ setzen; ein neues Foto gleichen Namens ersetzt sie."""
    rel = photo.name
    lines = manifest.read_text(encoding="utf-8").splitlines() if manifest.exists() else []
    lines = [line for line in lines if line.split("\t")[0] != rel]
    stamp = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    lines.append(f"{rel}\t{apk_sha}\t{hashlib.sha256(photo.read_bytes()).hexdigest()}\t{stamp}")
    manifest.write_text("\n".join(sorted(lines)) + "\n", encoding="utf-8")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("prefix")
    ap.add_argument("name")
    ap.add_argument("--small", type=Path)
    args = ap.parse_args(argv)
    apk = common.installed_apk_sha256()  # zuerst: ohne App kein Foto ohne Herkunft
    png = common.adb("exec-out", "screencap", "-p", binary=True)
    if not png.startswith(PNG_MAGIC):
        print("screencap lieferte kein PNG", file=sys.stderr)
        return 1
    common.SCREENS.mkdir(parents=True, exist_ok=True)
    photo = common.SCREENS / f"{args.prefix}-{args.name}.png"
    photo.write_bytes(png)
    record(photo, apk, common.MANIFEST)
    print(f"{photo} (APK {apk[:12]})")
    if args.small:
        try:
            from PIL import Image
        except ImportError:
            print("Pillow fehlt — keine verkleinerte Kopie")
            return 0
        args.small.mkdir(parents=True, exist_ok=True)
        image = Image.open(photo)
        image.thumbnail((540, 1212))
        image.save(args.small / photo.name)
        print(f"klein: {args.small / photo.name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
