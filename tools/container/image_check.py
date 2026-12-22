"""Track-Bild auf OpenAndroMaps gegen das MapLibre-Bild desselben Tracks prüfen (Goal 2026-12-08-trailscout-mapsforge, E2).

  python3 tools/container/image_check.py OAM.png MAPLIBRE.png --log LOGCAT.txt

MapLibre rechnet die Lage der Linie selbst (MapSnapshot.pixelForLatLng) und gilt als Bezug; das OAM-Bild legt Kacheln
und Linie nach eigener Mercator-Rechnung (TileFrame). Referenzpunkte: Start, Mitte, Ziel aus den Messzeilen
„Referenz <Art> <Name> lat,lon -> x,y“ in Koordinaten des ganzen Bildes, Tag TsImage) ; der Kartenausschnitt wird in beiden Bildern
übereinandergelegt (Gebäudeflächen, Farbe je Stil per --ml-building/--oam-building; Linie ausgeblendet, Verschiebung ±R px mit bester Korrelation, ganzer
Ausschnitt; je Viertel zur Kontrolle des Maßstabs). Deckungs-
fehler = Unterschied der Linienlage minus Verschiebung der Karte: liegt die Linie im OAM-Bild auf derselben Stelle der
Karte wie im MapLibre-Bild, ist er 0. Dazu: grüner Startpunkt im OAM-Bild an der geloggten Stelle.
Exit 1 bei Fehler > --max-px (Standard 2), bei einem Viertel, dessen Versatz mehr als --max-px vom ganzen Ausschnitt
abweicht (Maßstab; Viertel mit Korrelation < MIN_CORRELATION zählen nicht), fehlenden Messzeilen oder Karten ohne
vergleichbare Gebäude.
"""
import argparse
import re
import sys

import numpy as np
from PIL import Image

HEADER = 170  # TrackImage.HEADER: Karte beginnt hier
MAP_HEIGHT = 810
LINE_RED = (0xE0, 0x45, 0x1F)
START_GREEN = (0x2E, 0x9D, 0x4F)
REF = re.compile(r"Referenz (MAPSFORGE|PMTILES) (start|mitte|ziel) ([\d.\-]+),([\d.\-]+) -> ([\d.\-]+),([\d.\-]+)")
NAMES = ("start", "mitte", "ziel")
MIN_CORRELATION = 0.5  # darunter ist die beste Verschiebung Zufall (Vorprobe 08.12.: 0,89 mit, 0,12 ohne Gebäude)


def parse_refs(log: str) -> dict[tuple[str, str], tuple[float, float]]:
    """(Art, Name) → Bildpunkt im Kartenausschnitt (x, y); die App loggt Koordinaten im ganzen Bild (Karte ab Zeile
    HEADER). Die letzte Zeile je Paar gilt."""
    refs = {}
    for m in REF.finditer(log):
        refs[(m.group(1), m.group(2))] = (float(m.group(5)), float(m.group(6)) - HEADER)
    return refs


def color_mask(rgb: np.ndarray, color: tuple[int, int, int], tol: int = 40) -> np.ndarray:
    return (np.abs(rgb.astype(int) - np.array(color)).sum(axis=2) <= tol)


def dilate(mask: np.ndarray, r: int) -> np.ndarray:
    out = mask.copy()
    for dy in range(-r, r + 1):
        for dx in range(-r, r + 1):
            out |= np.roll(np.roll(mask, dy, axis=0), dx, axis=1)
    return out


def map_shift(a: np.ndarray, b: np.ndarray, ignore: np.ndarray, center: tuple[float, float], window: int,
              radius: int) -> tuple[float, float, float]:
    """Verschiebung (dx, dy) von Merkmal b gegen Merkmal a im Fenster um [center], bei der beide am besten passen
    (Korrelation, auf Zehntel genau per Parabel durch die Nachbarn), und die Korrelation dort. Positiv = Inhalt liegt
    in b weiter rechts/unten. Korrelation −2 = zu wenig Merkmal im Fenster."""
    h, w = a.shape
    cx, cy = int(round(center[0])), int(round(center[1]))
    half = window // 2
    x0, x1 = max(radius, cx - half), min(w - radius, cx + half)
    y0, y1 = max(radius, cy - half), min(h - radius, cy + half)
    pa = a[y0:y1, x0:x1]
    keep = ~ignore[y0:y1, x0:x1]
    scores = {}
    for dy in range(-radius, radius + 1):
        for dx in range(-radius, radius + 1):
            pb = b[y0 + dy:y1 + dy, x0 + dx:x1 + dx]
            k = keep & ~ignore[y0 + dy:y1 + dy, x0 + dx:x1 + dx]
            va, vb = pa[k], pb[k]
            if va.size >= 100 and va.std() > 0 and vb.std() > 0:
                scores[(dx, dy)] = float(np.corrcoef(va, vb)[0, 1])
    if not scores:
        return 0.0, 0.0, -2.0
    (dx, dy), best = max(scores.items(), key=lambda kv: kv[1])

    def refine(minus: float | None, plus: float | None) -> float:
        if minus is None or plus is None or minus - 2 * best + plus >= 0:
            return 0.0
        return (minus - plus) / (2 * (minus - 2 * best + plus))

    fx = refine(scores.get((dx - 1, dy)), scores.get((dx + 1, dy)))
    fy = refine(scores.get((dx, dy - 1)), scores.get((dx, dy + 1)))
    return dx + fx, dy + fy, best


def green_center(rgb: np.ndarray, near: tuple[float, float], radius: int = 30) -> tuple[float, float] | None:
    """Mittelpunkt der grünen Startmarke im Umkreis von [near] (Bildkoordinaten der Karte)."""
    mask = color_mask(rgb, START_GREEN, 30)
    ys, xs = np.nonzero(mask)
    sel = (np.abs(xs - near[0]) <= radius) & (np.abs(ys - near[1]) <= radius)
    if not sel.any():
        return None
    return float(xs[sel].mean()), float(ys[sel].mean())


def check(oam_png: str, ml_png: str, log: str, max_px: float, radius: int = 12,
          ml_building: tuple[int, int, int] = (215, 214, 211), oam_building: tuple[int, int, int] = (231, 223, 222)) -> int:
    refs = parse_refs(log)
    missing = [(k, n) for k in ("MAPSFORGE", "PMTILES") for n in NAMES if (k, n) not in refs]
    if missing:
        print(f"FEHLER: Messzeilen fehlen: {missing} (setprop log.tag.TsImage DEBUG?)")
        return 1
    oam_img = Image.open(oam_png).convert("RGB")
    ml_img = Image.open(ml_png).convert("RGB")
    oam = np.asarray(oam_img)[HEADER:HEADER + MAP_HEIGHT]
    ml = np.asarray(ml_img)[HEADER:HEADER + MAP_HEIGHT]
    line = dilate(color_mask(oam, LINE_RED) | color_mask(ml, LINE_RED) | color_mask(oam, START_GREEN) | color_mask(ml, START_GREEN), 12)
    # Merkmal: Gebäudeflächen — beide Stile zeichnen sie als einfarbige Flächen an derselben Stelle (Farben je Stil).
    fa = color_mask(ml, ml_building, 8).astype(float)
    fb = color_mask(oam, oam_building, 8).astype(float)
    # Verschiebung der Karte: ganzer Ausschnitt (ein Bildbereich allein hat in hellen Flächen zu wenig Kanten), dazu je
    # Viertel zur Kontrolle, dass beide Bilder denselben Maßstab haben (dann verschieben sich alle Viertel gleich).
    h, w = ml.shape[:2]
    dx, dy, r = map_shift(fa, fb, line, (w / 2, h / 2), max(w, h), radius)
    if r < MIN_CORRELATION:
        # Zu wenig Gebäude (Wald, Felder) oder falsche Gebäudefarbe: der Versatz der Karten ist nicht gemessen.
        print(f"FEHLER: Karte nicht vergleichbar (Gebäude-Korrelation {r:.2f} < {MIN_CORRELATION}); "
              "Track mit Bebauung wählen oder --ml-building/--oam-building prüfen")
        return 1
    print(f"Karte OAM gegen MapLibre verschoben {dx:+.1f},{dy:+.1f} (Gebäude, Korrelation {r:.2f})")
    scale_off = 0.0  # größte Abweichung eines Viertels vom Gesamtversatz
    rated = 0
    for qx, qy in ((0.25, 0.25), (0.75, 0.25), (0.25, 0.75), (0.75, 0.75)):
        qdx, qdy, qr = map_shift(fa, fb, line, (w * qx, h * qy), min(w, h) // 2, radius)
        note = ""
        if qr >= MIN_CORRELATION:
            scale_off = max(scale_off, abs(qdx - dx), abs(qdy - dy))
            rated += 1
        else:
            note = ", zu wenig Gebäude: nicht bewertet"
        print(f"  Viertel {int(qx * 4)}/{int(qy * 4)}: {qdx:+.1f},{qdy:+.1f} (Korrelation {qr:.2f}{note})")
    if scale_off > max_px:
        print(f"FEHLER: Maßstab: ein Viertel weicht {scale_off:.1f} px vom Versatz des ganzen Ausschnitts ab "
              f"(Grenze {max_px} px)")
    worst = 0.0
    for name in NAMES:
        ox, oy = refs[("MAPSFORGE", name)]
        mx, my = refs[("PMTILES", name)]
        ex, ey = (ox - mx) - dx, (oy - my) - dy
        worst = max(worst, abs(ex), abs(ey))
        print(f"{name}: Linie OAM {ox:.1f},{oy:.1f} / MapLibre {mx:.1f},{my:.1f}; Deckungsfehler {ex:+.1f},{ey:+.1f} px")
    start = green_center(oam, refs[("MAPSFORGE", "start")])
    if start is None:
        print("FEHLER: grüne Startmarke im OAM-Bild nicht gefunden")
        return 1
    sx, sy = refs[("MAPSFORGE", "start")]
    print(f"Startmarke im OAM-Bild bei {start[0]:.1f},{start[1]:.1f} (geloggt {sx:.1f},{sy:.1f})")
    worst = max(worst, abs(start[0] - sx), abs(start[1] - sy))
    w, h = oam_img.size
    passed = worst <= max_px and scale_off <= max_px
    print(f"{'ok' if passed else 'FEHLER'}: {w} x {h} PNG, Linie ± {worst:.1f} px an 3 Referenzpunkten, "
          f"Viertel ± {scale_off:.1f} px ({rated}/4 bewertet; Grenze {max_px} px)")
    return 0 if passed else 1


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("oam")
    ap.add_argument("maplibre")
    ap.add_argument("--log", required=True, help="Logcat mit den Messzeilen (Tag TsImage)")
    ap.add_argument("--max-px", type=float, default=2.0)
    ap.add_argument("--ml-building", default="215,214,211", help="Gebäudefarbe im MapLibre-Stil (R,G,B)")
    ap.add_argument("--oam-building", default="231,223,222", help="Gebäudefarbe im OAM-Stil (R,G,B; Elevate)")
    args = ap.parse_args(argv)
    with open(args.log, encoding="utf-8", errors="replace") as f:
        log = f.read()
    rgb = lambda text: tuple(int(v) for v in text.split(","))  # noqa: E731
    return check(args.oam, args.maplibre, log, args.max_px, ml_building=rgb(args.ml_building), oam_building=rgb(args.oam_building))


if __name__ == "__main__":
    sys.exit(main())
