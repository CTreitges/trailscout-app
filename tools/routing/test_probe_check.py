import json
from pathlib import Path

import probe_check

GPX = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1" version="1.1">
<rte>{rte}</rte><trk><trkseg>{trk}</trkseg></trk></gpx>"""


def write_route(folder: Path, name: str, points: int, hints: int) -> None:
    rte = '<rtept lat="1" lon="1"><desc>start</desc><extensions><time>1</time></extensions></rtept>'
    rte += '<rtept lat="1" lon="1"><extensions><turn>TL</turn></extensions></rtept>' * hints
    trk = '<trkpt lat="1" lon="1"/>' * points
    (folder / f"{name}.gpx").write_text(GPX.format(rte=rte, trk=trk), encoding="utf-8")


def write_timing(folder: Path, names: list[str]) -> None:
    data = {n: {"profile": "p", "lonlats": "x", "time_ms": 100} for n in names}
    (folder / "timing.json").write_text(json.dumps(data), encoding="utf-8")


def test_two_good_routes_pass(tmp_path):
    write_route(tmp_path, "hike", 60, 3)
    write_route(tmp_path, "bike", 50, 5)
    write_timing(tmp_path, ["hike", "bike"])
    ok, line = probe_check.check(tmp_path)
    assert ok
    assert line.startswith("routes 2,") and "time_ms 200" in line


def test_start_point_is_not_a_hint(tmp_path):
    write_route(tmp_path, "hike", 60, 2)  # nur start + 2 Abbiegungen
    write_route(tmp_path, "bike", 60, 3)
    write_timing(tmp_path, ["hike", "bike"])
    ok, line = probe_check.check(tmp_path)
    assert not ok and "voicehints ≥ 3 each: False" in line


def test_too_few_points_fails(tmp_path):
    write_route(tmp_path, "hike", 49, 3)
    write_route(tmp_path, "bike", 60, 3)
    write_timing(tmp_path, ["hike", "bike"])
    assert not probe_check.check(tmp_path)[0]


def test_one_route_only_fails(tmp_path):
    write_route(tmp_path, "hike", 60, 3)
    write_timing(tmp_path, ["hike"])
    ok, line = probe_check.check(tmp_path)
    assert not ok and line.startswith("routes 1,")
