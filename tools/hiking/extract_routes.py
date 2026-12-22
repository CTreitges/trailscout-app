"""Extract OSM hiking route relations (route=hiking|foot) from .osm.pbf files into one GeoJSON.

Probe for Locus-Craft Teil 6 (ADR 0002). Reads untrusted downloads only as data via pyosmium.
Usage: python3 -P -X utf8 extract_routes.py <out.geojson> <west,south,east,north> <file.osm.pbf>...
"""
# Context7: pyosmium v4.3.2 (FileProcessor mit Entity-Auswahl NODE|WAY + with_locations, location.valid())
import json
import re
import sys

ROUTE_VALUES = {"hiking", "foot"}
KEEP_TAGS = ("name", "ref", "network", "osmc:symbol")
# osmc:symbol waycolor -> display colour (own choice, not from any app style)
WAYCOLORS = {
    "red": "#e0533d", "blue": "#2b6cb0", "green": "#2f855a", "yellow": "#d69e2e",
    "black": "#222222", "white": "#888888", "orange": "#dd6b20", "purple": "#805ad5",
    "brown": "#8b5a2b",
}
DEFAULT_COLOR = "#c2185b"
HEX_COLOR = re.compile(r"#[0-9a-f]{3}([0-9a-f]{3})?")
USAGE = "usage: extract_routes.py <out.geojson> <west,south,east,north> <file.osm.pbf>..."


def route_color(tags):
    """Line colour from osmc:symbol waycolor, else a valid colour tag, else default."""
    symbol = tags.get("osmc:symbol", "")
    waycolor = symbol.split(":", 1)[0].strip().lower() if symbol else ""
    if waycolor in WAYCOLORS:
        return WAYCOLORS[waycolor]
    colour = tags.get("colour", "").strip().lower()
    if colour in WAYCOLORS:
        return WAYCOLORS[colour]
    if HEX_COLOR.fullmatch(colour):
        return colour
    return DEFAULT_COLOR


def is_hiking_route(tags):
    return tags.get("type") in ("route", "superroute") and tags.get("route") in ROUTE_VALUES


def is_container(tags):
    """Superroute that may group hiking routes even without its own route tag."""
    return tags.get("type") == "superroute" and tags.get("route", "hiking") in ROUTE_VALUES


def superroute_names(relations):
    """Map relation id -> names of all ancestor relations (transitively), joined with ' / '."""
    parents = {}
    for pid, rel in relations.items():
        for child in rel["relations"]:
            if child in relations:
                parents.setdefault(child, set()).add(pid)
    result = {}
    for rid in relations:
        names, seen, todo = set(), set(), list(parents.get(rid, ()))
        while todo:
            pid = todo.pop()
            if pid in seen or pid == rid:
                continue
            seen.add(pid)
            name = relations[pid]["tags"].get("name")
            if name:
                names.add(name)
            todo.extend(parents.get(pid, ()))
        if names:
            result[rid] = " / ".join(sorted(names))
    return result


def overlaps_bbox(coords, bbox):
    """True if the bounding box of the line overlaps bbox (exact clipping is left to tippecanoe)."""
    west, south, east, north = bbox
    lons = [lon for lon, _ in coords]
    lats = [lat for _, lat in coords]
    return min(lons) <= east and max(lons) >= west and min(lats) <= north and max(lats) >= south


def build_features(relations, way_coords, bbox):
    """One MultiLineString feature per hiking relation with at least one way touching bbox."""
    parents = superroute_names(relations)
    features = []
    for rid, rel in sorted(relations.items()):
        tags = rel["tags"]
        if not is_hiking_route(tags):
            continue
        lines = [way_coords[w] for w in rel["ways"] if w in way_coords and len(way_coords[w]) >= 2]
        if not lines or not any(overlaps_bbox(line, bbox) for line in lines):
            continue
        props = {"osm_id": rid, "route": tags.get("route")}
        for key in KEEP_TAGS:
            if key in tags:
                props[key.replace(":", "_")] = tags[key]
        props["color"] = route_color(tags)
        if rid in parents:
            props["superroute"] = parents[rid]
        features.append({
            "type": "Feature",
            "properties": props,
            "geometry": {"type": "MultiLineString", "coordinates": lines},
        })
    return features


def read_relations(paths):
    """Hiking routes and their superroutes; a relation in several files is taken from the first."""
    import osmium
    relations = {}
    for path in paths:
        for rel in osmium.FileProcessor(path, osmium.osm.RELATION):
            tags = dict(rel.tags)
            if rel.id in relations or not (is_hiking_route(tags) or is_container(tags)):
                continue
            relations[rel.id] = {
                "tags": tags,
                "ways": [m.ref for m in rel.members if m.type == "w"],
                "relations": [m.ref for m in rel.members if m.type == "r"],
            }
    return relations


def read_ways(paths, needed):
    """Coordinates of the needed ways; nodes without location are skipped, lines < 2 points dropped."""
    import osmium
    coords = {}
    for path in paths:
        fp = osmium.FileProcessor(path, osmium.osm.NODE | osmium.osm.WAY).with_locations()
        for obj in fp:
            if not obj.is_way() or obj.id not in needed or obj.id in coords:
                continue
            line = [(round(n.lon, 6), round(n.lat, 6)) for n in obj.nodes if n.location.valid()]
            if len(line) >= 2:
                coords[obj.id] = line
    return coords


def main(argv):
    if len(argv) < 3:
        print(USAGE, file=sys.stderr)
        return 2
    out_path, bbox_text, *paths = argv
    bbox = tuple(float(v) for v in bbox_text.split(","))
    if len(bbox) != 4:
        print(USAGE, file=sys.stderr)
        return 2
    relations = read_relations(paths)
    needed = {w for rel in relations.values() for w in rel["ways"]}
    way_coords = read_ways(paths, needed)
    features = build_features(relations, way_coords, bbox)
    with open(out_path, "w", encoding="utf-8") as fh:
        json.dump({"type": "FeatureCollection", "features": features}, fh, ensure_ascii=False)
    print(f"relations={len(relations)} ways_needed={len(needed)} ways_found={len(way_coords)} "
          f"features={len(features)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
