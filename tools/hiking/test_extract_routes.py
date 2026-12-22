import json

import pytest

from extract_routes import build_features, is_hiking_route, main, route_color, superroute_names

BBOX = (5.85, 49.85, 7.45, 50.85)


def rel(name, ways=(), relations=(), **tags):
    tags = {"type": "route", "route": "hiking", "name": name, **tags}
    return {"tags": tags, "ways": list(ways), "relations": list(relations)}


def test_route_color_from_osmc_symbol_waycolor():
    assert route_color({"osmc:symbol": "blue:white:blue_bar"}) == "#2b6cb0"


def test_route_color_falls_back_to_colour_then_default():
    assert route_color({"colour": "#123456"}) == "#123456"
    assert route_color({"colour": "#abc"}) == "#abc"
    assert route_color({"osmc:symbol": "unknownthing"}) == "#c2185b"
    assert route_color({}) == "#c2185b"


def test_route_color_rejects_invalid_hex_colour():
    assert route_color({"colour": "#red"}) == "#c2185b"
    assert route_color({"colour": "#12g456"}) == "#c2185b"


def test_is_hiking_route_accepts_superroute_and_rejects_bicycle():
    assert is_hiking_route({"type": "route", "route": "hiking"})
    assert is_hiking_route({"type": "superroute", "route": "foot"})
    assert not is_hiking_route({"type": "route", "route": "bicycle"})


def test_child_gets_superroute_name_and_outside_routes_are_dropped():
    relations = {
        1: rel("Eifelsteig", relations=[2]),
        2: rel("Etappe 1", ways=[10, 11], **{"osmc:symbol": "red:white"}),
        3: rel("Weit weg", ways=[12]),
    }
    coords = {10: [(6.1, 50.7), (6.2, 50.7)], 11: [(6.2, 50.7)], 12: [(9.0, 52.0), (9.1, 52.0)]}
    assert superroute_names(relations) == {2: "Eifelsteig"}
    features = build_features(relations, coords, BBOX)
    assert [f["properties"]["osm_id"] for f in features] == [2]
    props = features[0]["properties"]
    assert props["superroute"] == "Eifelsteig"
    assert props["osmc_symbol"] == "red:white"
    assert props["color"] == "#e0533d"
    # way 11 has a single point -> skipped, missing way ids are ignored
    assert features[0]["geometry"]["coordinates"] == [[(6.1, 50.7), (6.2, 50.7)]]


def test_stage_two_levels_down_gets_top_level_name():
    relations = {
        1: {"tags": {"type": "superroute", "name": "Eifelsteig"}, "ways": [], "relations": [2]},
        2: rel("Eifelsteig Abschnitt Nord", relations=[3]),
        3: rel("Etappe 1", ways=[10]),
    }
    coords = {10: [(6.1, 50.7), (6.2, 50.7)]}
    names = superroute_names(relations)
    assert names[3] == "Eifelsteig / Eifelsteig Abschnitt Nord"
    features = build_features(relations, coords, BBOX)
    # the superroute without route tag produces no feature of its own
    assert [f["properties"]["osm_id"] for f in features] == [3]


def test_superroute_cycle_does_not_hang():
    relations = {1: rel("A", relations=[2]), 2: rel("B", relations=[1])}
    assert superroute_names(relations) == {1: "B", 2: "A"}


def test_way_crossing_bbox_without_vertex_inside_is_kept():
    relations = {5: rel("Grenzweg", ways=[20])}
    # cuts the south-west corner: at lon 5.85 the line is at lat 49.90 (inside), both vertices outside
    coords = {20: [(5.80, 49.95), (5.95, 49.80)]}
    assert [f["properties"]["osm_id"] for f in build_features(relations, coords, BBOX)] == [5]


def test_only_documented_fields_are_written():
    relations = {7: rel("R", ways=[30], ref="R7", network="lwn", colour="#123456", website="https://x")}
    coords = {30: [(6.1, 50.7), (6.2, 50.7)]}
    props = build_features(relations, coords, BBOX)[0]["properties"]
    assert set(props) == {"osm_id", "route", "name", "ref", "network", "color"}


def test_main_rejects_missing_arguments(capsys):
    assert main(["out.geojson", "5.85,49.85,7.45,50.85"]) == 2
    assert "usage" in capsys.readouterr().err
    assert main(["out.geojson", "1,2,3", "x.pbf"]) == 2


OPL_A = """\
n1 v1 x6.1 y50.7
n2 v1 x6.2 y50.7
n3 v1 x6.3 y50.7
w10 v1 Nn1,n2,n3
w11 v1 Nn1,n99
w12 v1 Nn98,n99
r2 v1 Ttype=route,route=hiking,name=Erster%20%Stand,network=lwn Mw10@,w11@,w12@
r3 v1 Ttype=route,route=bicycle,name=Rad Mw10@
r4 v1 Ttype=superroute,name=Eifelsteig Mr2@
"""
OPL_B = """\
n5 v1 x6.4 y50.6
n6 v1 x6.5 y50.6
w13 v1 Nn5,n6
r2 v1 Ttype=route,route=hiking,name=Zweiter%20%Stand Mw13@
r6 v1 Ttype=route,route=foot,name=Spaziergang Mw13@
"""


def test_main_reads_osm_files_end_to_end(tmp_path):
    pytest.importorskip("osmium")
    a, b = tmp_path / "a.opl", tmp_path / "b.opl"
    a.write_text(OPL_A, encoding="utf-8")
    b.write_text(OPL_B, encoding="utf-8")
    out = tmp_path / "out.geojson"
    assert main([str(out), "5.85,49.85,7.45,50.85", str(a), str(b)]) == 0
    features = {f["properties"]["osm_id"]: f for f in json.loads(out.read_text(encoding="utf-8"))["features"]}
    # bicycle route dropped, superroute has no own feature, r2 taken from the first file
    assert sorted(features) == [2, 6]
    assert features[2]["properties"]["name"] == "Erster Stand"
    assert features[2]["properties"]["superroute"] == "Eifelsteig"
    # w11 keeps only one valid node -> dropped, w12 has none -> dropped
    assert features[2]["geometry"]["coordinates"] == [[[6.1, 50.7], [6.2, 50.7], [6.3, 50.7]]]
    assert features[6]["geometry"]["coordinates"] == [[[6.4, 50.6], [6.5, 50.6]]]
