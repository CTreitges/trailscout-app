"""Own TrailScout icons (ic_ts_*): strict path reader, SVG template -> VectorDrawable, small renderer for the test.

Usage: python3 -X utf8 tools/ts_icons.py write   # templates tools/ts_icons_ref/svg/*.svg -> app/src/main/res/drawable/*.xml

The path form is deliberately narrower than SVG: every number stands alone, one space between tokens, one arc per
command, arc flags as single tokens. Older Android path readers misread packed flags ("a10 10 0 100 20").
After a template change the reference picture must be renewed as well: tools/ts_icons_ref/README.md.
"""
import math
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
DRAWABLES = RES / "drawable"
REF = Path(__file__).resolve().parent / "ts_icons_ref"
ANDROID = "{http://schemas.android.com/apk/res/android}"
SVG = "{http://www.w3.org/2000/svg}"

# Template color -> palette token (colors.xml is the only color source).
TOKENS = {"#E3E9E3": "ts_onSurface", "#6FD9C7": "ts_primary", "#00382F": "ts_onPrimary", "#0F5B50": "ts_primaryContainer"}
PARAMS = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "A": 7, "Z": 0}
NUMBER = re.compile(r"-?\d+(\.\d+)?")


class IconError(ValueError):
    """The icon uses something a VectorDrawable does not draw or a path reader may misread."""


def parse_path(data):
    """Strictly reads path data into [(command, [numbers])]; raises IconError on anything ambiguous."""
    out = []
    for part in re.findall(r"[A-Za-z][^A-Za-z]*", data) or [""]:
        cmd, tokens = part[:1], part[1:].split()
        need = PARAMS.get(cmd.upper())
        if need is None:
            raise IconError(f"unbekannter Befehl {cmd!r} in {data!r}")
        bad = [t for t in tokens if not NUMBER.fullmatch(t)]
        if bad:
            raise IconError(f"{part.strip()!r}: {bad[0]!r} ist keine einzeln stehende Zahl")
        if need == 0 and tokens or need and (not tokens or len(tokens) % need):
            raise IconError(f"{part.strip()!r}: {len(tokens)} Parameter, erwartet {need}")
        if cmd in "aA" and (len(tokens) != 7 or tokens[3] not in "01" or tokens[4] not in "01"):
            raise IconError(f"{part.strip()!r}: je Bogen ein Befehl mit getrennten Flags 0/1")
        out.append((cmd, [float(t) for t in tokens]))
    if not out or out[0][0] != "M" or not data.startswith("M"):
        raise IconError(f"Pfad beginnt nicht mit M: {data!r}")
    return out


def _attributes(element, allowed, where):
    extra = sorted(set(element.attrib) - allowed)
    if extra:
        raise IconError(f"{where}: nicht unterstützt: {', '.join(e.replace(ANDROID, 'android:') for e in extra)}")


def read_svg(path):
    """Template -> layers. Only plain paths; no dashes, circles, transforms or opacity, because the drawable would lose them."""
    root, layers = ET.parse(path).getroot(), []
    if root.get("viewBox") != "0 0 24 24":
        raise IconError(f"{path.name}: viewBox ist nicht 0 0 24 24")
    for el in root:
        if el.tag != SVG + "path":
            raise IconError(f"{path.name}: Element {el.tag.replace(SVG, '')} statt path")
        _attributes(el, {"d", "fill", "fill-rule", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin"}, path.name)
        fill, stroke = el.get("fill"), el.get("stroke")
        if stroke and (el.get("stroke-linecap"), el.get("stroke-linejoin")) != ("round", "round"):
            raise IconError(f"{path.name}: Linie ohne runde Enden und Ecken")
        layers.append({"d": el.get("d"), "evenodd": el.get("fill-rule") == "evenodd",
                       "fill": None if fill == "none" else _token(fill, path.name),
                       "stroke": _token(stroke, path.name) if stroke else None, "width": float(el.get("stroke-width", 0))})
        parse_path(el.get("d"))
    return layers


def _token(color, where):
    if color not in TOKENS:
        raise IconError(f"{where}: Farbe {color} gehört zu keinem ts_-Token")
    return TOKENS[color]


def read_drawable(path):
    """VectorDrawable -> layers, equally strict: size, known attributes and palette colors only (no tint)."""
    root, layers, a = ET.parse(path).getroot(), [], ANDROID
    size = {a + "width": "24dp", a + "height": "24dp", a + "viewportWidth": "24", a + "viewportHeight": "24"}
    if root.tag != "vector" or root.attrib != size:
        raise IconError(f"{path.name}: Kopf ist nicht 24 dp im 24er-Raster ohne weitere Angaben: {root.attrib}")
    for el in root:
        if el.tag != "path":
            raise IconError(f"{path.name}: Element {el.tag} statt path")
        _attributes(el, {a + n for n in ("pathData", "fillColor", "fillType", "strokeColor", "strokeWidth", "strokeLineCap", "strokeLineJoin")}, path.name)
        colors = {}
        for kind in ("fill", "stroke"):
            value = el.get(a + kind + "Color")
            if value and not re.fullmatch(r"@color/ts_\w+", value):
                raise IconError(f"{path.name}: feste Farbe {value}")
            colors[kind] = value.split("/")[1] if value else None
        if not any(colors.values()):
            raise IconError(f"{path.name}: Pfad ohne Farbe ist unsichtbar")
        if colors["stroke"] and (el.get(a + "strokeLineCap"), el.get(a + "strokeLineJoin")) != ("round", "round"):
            raise IconError(f"{path.name}: Linie ohne runde Enden und Ecken")
        parse_path(el.get(a + "pathData"))
        layers.append({"d": el.get(a + "pathData"), "evenodd": el.get(a + "fillType") == "evenOdd", **colors,
                       "width": float(el.get(a + "strokeWidth", 0))})
    return layers


def palette():
    return {c.get("name"): c.text for c in ET.parse(RES / "values/colors.xml").getroot().iter("color")}


def to_drawable(layers):
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           "<!-- Eigenes TrailScout-Zeichen (docs/design/map-screen.md §5.1). Erzeugt aus tools/ts_icons_ref/svg mit tools/ts_icons.py. -->",
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    android:width="24dp"', '    android:height="24dp"', '    android:viewportWidth="24"', '    android:viewportHeight="24">']
    for p in layers:
        attrs = []
        if p["fill"]:
            attrs.append(f'android:fillColor="@color/{p["fill"]}"')
        if p["evenodd"]:
            attrs.append('android:fillType="evenOdd"')
        if p["stroke"]:
            attrs += [f'android:strokeColor="@color/{p["stroke"]}"', f'android:strokeWidth="{p["width"]:g}"',
                      'android:strokeLineCap="round"', 'android:strokeLineJoin="round"']
        attrs.append(f'android:pathData="{p["d"]}"')
        out.append("    <path\n        " + "\n        ".join(attrs) + " />")
    return "\n".join(out + ["</vector>", ""])


# --- renderer ---------------------------------------------------------------------------------------------------------

def _arc(p0, rx, ry, rotation, large, sweep, p1, steps=48):
    """SVG 1.1 appendix F.6.5: endpoint to center form, sampled."""
    if p0 == p1 or not rx or not ry:
        return [p1]
    phi = math.radians(rotation)
    c, s = math.cos(phi), math.sin(phi)
    dx, dy = (p0[0] - p1[0]) / 2, (p0[1] - p1[1]) / 2
    x, y = c * dx + s * dy, -s * dx + c * dy
    grow = max(1.0, math.sqrt((x / rx) ** 2 + (y / ry) ** 2))
    rx, ry = rx * grow, ry * grow
    den = (rx * y) ** 2 + (ry * x) ** 2
    k = math.sqrt(max(0.0, (rx * ry) ** 2 / den - 1)) * (-1 if large == sweep else 1)
    cx, cy = k * rx * y / ry, -k * ry * x / rx
    start, end = math.atan2((y - cy) / ry, (x - cx) / rx), math.atan2((-y - cy) / ry, (-x - cx) / rx)
    delta = (end - start) % (2 * math.pi) - (0 if sweep else 2 * math.pi)
    mx, my = (p0[0] + p1[0]) / 2, (p0[1] + p1[1]) / 2
    pts = []
    for i in range(1, steps + 1):
        t = start + delta * i / steps
        ex, ey = rx * math.cos(t) + cx, ry * math.sin(t) + cy
        pts.append((c * ex - s * ey + mx, s * ex + c * ey + my))
    return pts


def flatten(data):
    """Path data -> [(points, closed)] in icon units."""
    subs, pts, pos, start, last = [], [], (0.0, 0.0), (0.0, 0.0), None
    for cmd, nums in parse_path(data):
        up, rel = cmd.upper(), cmd.islower()
        if up == "Z":
            subs.append((pts, True))
            pts, pos, last = [], start, None
            continue
        n = PARAMS[up]
        for i in range(0, len(nums), n):
            v = nums[i:i + n]
            ox, oy = pos if rel else (0.0, 0.0)
            if up == "M" and i == 0:
                if pts:
                    subs.append((pts, False))
                pos = start = (v[0] + ox, v[1] + oy)
                pts = [pos]
                continue
            pts = pts or [pos]
            if up == "H":
                new = [(v[0] + ox, pos[1])]
            elif up == "V":
                new = [(pos[0], v[0] + oy)]
            elif up == "A":
                new = _arc(pos, v[0], v[1], v[2], v[3], v[4], (v[5] + ox, v[6] + oy))
            elif up in "CS":
                ctrl = [(v[j] + ox, v[j + 1] + oy) for j in range(0, n, 2)]
                if up == "S":
                    ctrl.insert(0, (2 * pos[0] - last[0], 2 * pos[1] - last[1]) if last else pos)
                q = [pos] + ctrl
                new = [tuple(sum(w * p[a] for w, p in zip(((1 - t) ** 3, 3 * t * (1 - t) ** 2, 3 * t * t * (1 - t), t ** 3), q)) for a in (0, 1))
                       for t in (k / 24 for k in range(1, 25))]
            else:
                new = [(v[0] + ox, v[1] + oy)]
            last = ctrl[1] if up in "CS" else None
            pts += new
            pos = new[-1]
    if pts:
        subs.append((pts, False))
    return subs


def _fill_mask(subs, n, scale, evenodd):
    wind = np.zeros((n, n + 1), int)
    for pts, _ in subs:
        for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
            if y0 == y1:
                continue
            sign, (xa, ya, xb, yb) = (1, (x0, y0, x1, y1)) if y0 < y1 else (-1, (x1, y1, x0, y0))
            rows = np.arange(max(0, math.ceil(ya * scale - .5)), min(n, math.ceil(yb * scale - .5)))
            x = xa + ((rows + .5) / scale - ya) * (xb - xa) / (yb - ya)
            np.add.at(wind, (rows, np.clip(np.ceil(x * scale - .5).astype(int), 0, n)), sign)
    wind = wind.cumsum(axis=1)[:, :n]
    return wind % 2 == 1 if evenodd else wind != 0


def _stroke_mask(subs, n, scale, width):
    """Round caps and joins = every sample closer than half the width to the line."""
    axis = (np.arange(n) + .5) / scale
    px, py = np.meshgrid(axis, axis)
    mask = np.zeros((n, n), bool)
    for pts, closed in subs:
        for (x0, y0), (x1, y1) in zip(pts, pts[1:] + (pts[:1] if closed else [])):
            dx, dy = x1 - x0, y1 - y0
            t = np.clip(((px - x0) * dx + (py - y0) * dy) / ((dx * dx + dy * dy) or 1), 0, 1)
            mask |= (px - x0 - t * dx) ** 2 + (py - y0 - t * dy) ** 2 <= (width / 2) ** 2
    return mask


def rgb(value):
    return np.array([int(value[i:i + 2], 16) for i in (1, 3, 5)], float)


def background(name):
    """Surface the icon stands on: the menu button is filled with primary, everything else is a dark surface."""
    return "ts_primary" if name == "ic_ts_menu" else "ts_surfaceContainerHigh"


def render(layers, size, ground, colors=None, oversample=4):
    """Layers -> RGB array (size x size x 3) on the ground token."""
    colors = colors or palette()
    n = size * oversample
    img = np.broadcast_to(rgb(colors[ground]), (size, size, 3)).copy()
    for p in layers:
        subs = flatten(p["d"])
        masks = [(p["fill"], lambda: _fill_mask(subs, n, n / 24, p["evenodd"])), (p["stroke"], lambda: _stroke_mask(subs, n, n / 24, p["width"]))]
        for token, mask in masks:
            if token:
                cover = mask().reshape(size, oversample, size, oversample).mean(axis=(1, 3))[..., None]
                img = img * (1 - cover) + rgb(colors[token]) * cover
    return img


def main():
    if sys.argv[1:] != ["write"]:
        sys.exit(__doc__)
    for svg in sorted((REF / "svg").glob("ic_ts_*.svg")):
        (DRAWABLES / f"{svg.stem}.xml").write_text(to_drawable(read_svg(svg)), encoding="utf-8")
        print(svg.stem)


if __name__ == "__main__":
    main()
