"""Own icons ic_ts_*: what the phone draws must be what the template shows (docs/design/map-screen.md §5.1).

The reference picture comes from Chromium, the comparison from our own renderer: a bug in one does not hide in the other.
"""
import re

import numpy as np
import pytest
from PIL import Image

import ts_icons as ti

NAMES = """menu record follow follow_off follow_wait emergency group_find group_plan group_go group_map group_tours group_help
search nearby coords route round measure weather point parking backstart bigview gps maps mode shade rotate library import
sharepos help settings""".split()
ICONS = [f"ic_ts_{n}" for n in NAMES]
CELL, COLUMNS = 96, 11


def reference(name):
    i = ICONS.index(name)
    x, y = i % COLUMNS * CELL, i // COLUMNS * CELL
    with Image.open(ti.REF / "reference.png") as img:
        return np.asarray(img.convert("RGB").crop((x, y, x + CELL, y + CELL)), float)


def wrong_share(a, b):
    """Share of clearly different pixels; edge smoothing differs by less than 64 of 255."""
    return float((np.abs(a - b).max(axis=2) > 64).mean())


def drawable(name):
    return ti.read_drawable(ti.DRAWABLES / f"{name}.xml")


def test_every_icon_of_the_table_exists_and_no_other():
    assert len(ICONS) == 33
    assert sorted(p.stem for p in ti.DRAWABLES.glob("ic_ts_*")) == sorted(ICONS)
    assert sorted(p.stem for p in (ti.REF / "svg").iterdir()) == sorted(ICONS)


@pytest.mark.parametrize("name", ICONS)
def test_drawable_looks_like_the_template(name):
    want = reference(name)
    assert wrong_share(ti.render(ti.read_svg(ti.REF / "svg" / f"{name}.svg"), CELL, ti.background(name)), want) < 0.002, "reference.png ist veraltet"
    assert wrong_share(ti.render(drawable(name), CELL, ti.background(name)), want) < 0.002


@pytest.mark.parametrize("name", ICONS)
def test_colors_exist_and_stand_out(name):
    """Every tone keeps 3:1 against the surface behind it (WCAG 1.4.11)."""
    colors = ti.palette()

    def luminance(token):
        c = ti.rgb(colors[token]) / 255
        return float(np.where(c <= .04045, c / 12.92, ((c + .055) / 1.055) ** 2.4) @ [.2126, .7152, .0722])

    ground = luminance(ti.background(name))
    for tone in {p[k] for p in drawable(name) for k in ("fill", "stroke")} - {None}:
        hi, lo = sorted((luminance(tone), ground), reverse=True)
        assert (hi + .05) / (lo + .05) >= 3, tone


def test_follow_states_differ_at_24_dp():
    """Off, searching and following must stay three pictures at the smallest size, by shape and not only by color."""
    shape = {}
    for n in ("follow", "follow_off", "follow_wait"):
        img = ti.render(drawable(f"ic_ts_{n}"), 24, "ts_surfaceContainer")
        shape[n] = np.abs(img - ti.rgb(ti.palette()["ts_surfaceContainer"])).max(axis=2) > 100
    ink = {n: int(m.sum()) for n, m in shape.items()}
    assert ink["follow_wait"] < 0.8 * ink["follow_off"] < 0.8 * ink["follow"], ink


def pieces(name):
    mask = np.abs(ti.render(drawable(name), 24, "ts_surfaceContainer") - ti.rgb(ti.palette()["ts_surfaceContainer"])).max(axis=2) > 60
    todo, count = {tuple(p) for p in np.argwhere(mask)}, 0
    while todo:
        count, stack = count + 1, [todo.pop()]
        while stack:
            y, x = stack.pop()
            near = {(y + a, x + b) for a in (-1, 0, 1) for b in (-1, 0, 1)} & todo
            todo -= near
            stack += near
    return count


def test_searching_arrow_is_broken_into_dashes():
    assert pieces("ic_ts_follow_off") == 1
    assert pieces("ic_ts_follow_wait") >= 5


@pytest.mark.parametrize("data", [
    "M 12 2 a 10 10 0 100 20 10 10 0 000-20 z",  # packed flags, two arcs in one command (ic_ts_record before the fix)
    "M 12 2 a 10 10 0 1 0 0 20 10 10 0 0 0 0 -20 z",  # two arcs in one command
    "M 14 6 a 7 7 0 010 14 h -3",  # packed flags
    "M 14 6 a 7 7 0 2 1 0 14",  # flag is neither 0 nor 1
    "M 12 3 l 7.5",  # half a point
    "M 12 3 l 7.5.5",  # two numbers in one token
    "M 12 3 z 4",
    "M 12 3 b 4 4",
    "l 4 4",
    "",
])
def test_ambiguous_paths_are_rejected(data):
    with pytest.raises(ti.IconError):
        ti.parse_path(data)


@pytest.mark.parametrize("body", [
    '<path fill="none" stroke="#E3E9E3" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" stroke-dasharray="2.5 3.5" d="M 1 1 L 9 9"/>',
    '<circle fill="#E3E9E3" cx="12" cy="12" r="4"/>',
    '<path fill="#E3E9E3" transform="scale(2)" d="M 1 1 L 9 9"/>',
    '<path fill="#123456" d="M 1 1 L 9 9"/>',
])
def test_svg_features_a_drawable_loses_are_rejected(body, tmp_path):
    f = tmp_path / "x.svg"
    f.write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">{body}</svg>', encoding="utf-8")
    with pytest.raises(ti.IconError):
        ti.read_svg(f)


@pytest.mark.parametrize("old, new", [
    ("@color/ts_onSurface", "#E3E9E3"),
    ('android:viewportWidth="24"', 'android:viewportWidth="960"'),
    ('android:width="24dp"', 'android:width="24dp" android:tint="@color/ts_primary"'),
    ("android:fillColor", "android:trimPathEnd"),
])
def test_unsuitable_drawables_are_rejected(old, new, tmp_path):
    text = (ti.DRAWABLES / "ic_ts_emergency.xml").read_text(encoding="utf-8")
    assert old in text
    f = tmp_path / "x.xml"
    f.write_text(text.replace(old, new), encoding="utf-8")
    with pytest.raises(ti.IconError):
        ti.read_drawable(f)


def test_a_lost_arc_is_seen():
    """The renderer comparison itself notices the original fault: the record ring without its second half."""
    layers = drawable("ic_ts_record")
    ring = next(p for p in layers if len(re.findall("a", p["d"])) == 4)
    ring["d"] = re.sub(r"( a [^a]*?) a [^a]*? z", r"\1 z", ring["d"], count=1)
    assert wrong_share(ti.render(layers, CELL, ti.background("ic_ts_record")), reference("ic_ts_record")) > 0.02
