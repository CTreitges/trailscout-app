"""Zwei Container-Fotos vergleichen (Gleichstand vor/nach einem Umbau), ohne die Statusleiste mit der Uhr.

  python3 tools/container/same.py <vorher.png> <nachher.png> [--top 80] [--tolerance 0] [--max-share 0]

Zählt Bildpunkte, deren Farbe sich in einem Kanal um mehr als --tolerance unterscheidet; die obersten --top Zeilen
(Statusleiste) zählen nicht. Exit 1, wenn die Größen verschieden sind oder der Anteil über --max-share liegt.
Braucht Pillow.
"""
import argparse
import sys
from pathlib import Path


def differing_share(before: Path, after: Path, top: int = 80, tolerance: int = 0) -> float:
    """Anteil der unterschiedlichen Bildpunkte unterhalb der Statusleiste; ValueError bei verschiedener Größe."""
    from PIL import Image, ImageChops

    a = Image.open(before).convert("RGB")
    b = Image.open(after).convert("RGB")
    if a.size != b.size:
        raise ValueError(f"Größe verschieden: {a.size} und {b.size}")
    if top < 0 or tolerance < 0:
        raise ValueError("--top und --tolerance dürfen nicht negativ sein")
    if a.height <= top:
        raise ValueError(f"Foto nur {a.height} Zeilen hoch, nichts unter --top {top} zu vergleichen")
    box = (0, min(top, a.height), a.width, a.height)
    red, green, blue = ImageChops.difference(a.crop(box), b.crop(box)).split()
    strongest = ImageChops.lighter(ImageChops.lighter(red, green), blue)
    pixels = strongest.width * strongest.height
    return sum(strongest.histogram()[tolerance + 1:]) / pixels


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("before", type=Path)
    ap.add_argument("after", type=Path)
    ap.add_argument("--top", type=int, default=80)
    ap.add_argument("--tolerance", type=int, default=0)
    ap.add_argument("--max-share", type=float, default=0.0)
    args = ap.parse_args(argv)
    try:
        share = differing_share(args.before, args.after, args.top, args.tolerance)
    except ValueError as e:
        print(f"{args.after.name}: {e}", file=sys.stderr)
        return 1
    same = share <= args.max_share
    print(f"{args.after.name}: {'gleich' if same else 'verschieden'} ({share:.4%} der Bildpunkte anders)")
    return 0 if same else 1


if __name__ == "__main__":
    sys.exit(main())
