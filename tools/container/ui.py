"""Bedienelemente im Container lesen oder antippen (spart Fotos), per uiautomator-XML (XML-Parser, kein Regex).

  python3 tools/container/ui.py dump            Text | Beschreibung | Mittelpunkt
  python3 tools/container/ui.py bounds          klickbare Elemente mit Größe in dp (Touch-Ziele ≥ 48 dp)
  python3 tools/container/ui.py tap "<Text>"    Element mit genau diesem Text oder dieser Beschreibung antippen
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import adb  # noqa: E402

DENSITY = 2.625  # Redroid 1080 × 2424 mit 420 dpi


def child_label(node: ET.Element) -> str:
    """Erster Text eines nicht klickbaren Kind-Elements — Compose legt die Beschriftung klickbarer Knöpfe in Kinder.
    Klickbare Kinder (z. B. ein Löschen-Knopf in einer Listenzeile) und ihr Inhalt zählen nicht."""
    for child in node.findall("node"):
        if child.get("clickable") == "true":
            continue
        label = child.get("text") or child.get("content-desc") or child_label(child)
        if label:
            return label
    return ""


def parse(xml: str) -> list[tuple[str, str, list[int], bool]]:
    result = []
    for node in ET.fromstring(xml).iter("node"):
        bounds = list(map(int, re.findall(r"\d+", node.get("bounds", "[0,0][0,0]"))))
        clickable = node.get("clickable") == "true"
        text = node.get("text", "") or (child_label(node) if clickable else "")
        result.append((text, node.get("content-desc", ""), bounds, clickable))
    return result


def center(bounds: list[int]) -> tuple[int, int]:
    return (bounds[0] + bounds[2]) // 2, (bounds[1] + bounds[3]) // 2


def read_nodes() -> list[tuple[str, str, list[int], bool]]:
    """Frischer Dump; scheitert er („could not get idle state“, z. B. bei bewegter Karte), nie die alte Datei lesen."""
    result = adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    if "dumped to" not in result:
        raise RuntimeError(f"uiautomator dump fehlgeschlagen: {result.strip()}")
    return parse(adb("exec-out", "cat", "/sdcard/ui.xml"))


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    mode = args[0] if args else "dump"
    try:
        nodes = read_nodes()
    except RuntimeError as err:
        print(err, file=sys.stderr)
        return 1
    if mode == "dump":
        for text, desc, bounds, _ in nodes:
            if text or desc:
                x, y = center(bounds)
                print(f"{text!r} | {desc!r} | {x},{y}")
        return 0
    if mode == "bounds":
        for text, desc, bounds, clickable in nodes:
            if clickable:
                w, h = bounds[2] - bounds[0], bounds[3] - bounds[1]
                print(f"{text[:30]!r} | {desc[:30]!r} | {round(w / DENSITY)}x{round(h / DENSITY)} dp")
        return 0
    if mode == "tap" and len(args) > 1:
        for text, desc, bounds, _ in nodes:
            if args[1] in (text, desc):
                x, y = center(bounds)
                adb("shell", "input", "tap", str(x), str(y))
                print(f"getippt {args[1]!r} bei {x},{y}")
                return 0
        print(f"nicht gefunden: {args[1]!r}", file=sys.stderr)
        return 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main())
