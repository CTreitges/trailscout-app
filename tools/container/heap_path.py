"""Wer hält eine beendete Activity fest? Kürzester Weg von einer GC-Wurzel zu ihr in einem Android-Heap-Dump.

  python3 tools/container/heap_path.py DUMP.hprof [--class de.ctreitges.locuscraft.MainActivity]
  python3 tools/container/heap_path.py --take DUMP.hprof     (Dump der laufenden App holen: am dumpheap, adb pull)

Liest das HPROF-Format von Android (`am dumpheap`, ohne hprof-conv) und sucht alle Objekte der Klasse; beendete
Activities (Feld `mDestroyed` = true) bekommen je einen Weg von der nächsten GC-Wurzel, schwache Verweise
(`java.lang.ref.Reference.referent`) zählen nicht. Ausgabe je Schritt: Klasse und Feld (bzw. Index, statisches Feld).
Exit 1, wenn eine beendete Activity festgehalten wird.
"""
import argparse
import mmap
import struct
import subprocess
import sys
import time
from collections import deque
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import PACKAGE, adb, adb_cmd  # noqa: E402

# Größe je Grundtyp (HPROF-Typcode); 2 = Objekt (Größe = id_size)
PRIM_SIZE = {4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}
ROOT_SKIP = {  # Unterrecord → Bytes nach der Objekt-Id (ohne die Id selbst), in Einheiten (u4 = 4, id = "id")
    0xFF: [], 0x01: ["id"], 0x02: [4, 4], 0x03: [4, 4], 0x04: [4], 0x05: [], 0x06: [4], 0x07: [], 0x08: [4, 4],
    0x89: [], 0x8A: [], 0x8B: [], 0x8C: [], 0x8D: [], 0x8E: [4, 4], 0x90: [],
}
NOT_A_ROOT = {0x90}  # ROOT_UNREACHABLE markiert Müll, der noch im Heap liegt
ROOT_NAMES = {0xFF: "unbekannt", 0x01: "JNI global", 0x02: "JNI lokal", 0x03: "Java-Stack", 0x04: "nativer Stack",
              0x05: "System-Klasse", 0x06: "Thread-Block", 0x07: "Monitor", 0x08: "Thread", 0x89: "String-Pool",
              0x8A: "Finalizer", 0x8B: "Debugger", 0x8C: "Referenz-Aufräumen", 0x8D: "VM intern", 0x8E: "JNI-Monitor",
              0x90: "unerreichbar"}


class Heap:
    def __init__(self, data: bytes):
        self.d = data
        end = data.find(b"\0")
        self.idsize = struct.unpack_from(">I", data, end + 1)[0]
        self.idfmt = ">I" if self.idsize == 4 else ">Q"
        self.strings: dict[int, str] = {}
        self.class_names: dict[int, str] = {}
        self.classes: dict[int, tuple[int, list[tuple[int, int]], list[tuple[int, int, int]]]] = {}  # super, fields, statics
        self.objects: dict[int, tuple[int, int]] = {}  # id → (Art, Position): Art 0 Instanz, 1 Objekt-Array, 2 Klasse
        self.instance_class: dict[int, int] = {}
        self.roots: list[tuple[int, int]] = []
        self._parse(end + 1 + 4 + 8)

    def rid(self, pos: int) -> int:
        return struct.unpack_from(self.idfmt, self.d, pos)[0]

    def _parse(self, pos: int) -> None:
        d = self.d
        while pos < len(d):
            tag, _, length = struct.unpack_from(">BII", d, pos)
            body = pos + 9
            if tag == 0x01:
                self.strings[self.rid(body)] = d[body + self.idsize:body + length].decode("utf-8", "replace")
            elif tag == 0x02:
                self.class_names[self.rid(body + 4)] = self.rid(body + 8 + self.idsize)  # Klasse → Namens-String
            elif tag in (0x0C, 0x1C):
                self._heap(body, body + length)
            pos = body + length
        self.class_names = {k: self.strings.get(v, "?").replace("/", ".") for k, v in self.class_names.items()}

    def _skip_value(self, t: int) -> int:
        return self.idsize if t == 2 else PRIM_SIZE[t]

    def _heap(self, pos: int, end: int) -> None:
        d, n = self.d, self.idsize
        while pos < end:
            sub = d[pos]
            pos += 1
            if sub in ROOT_SKIP:
                if sub not in NOT_A_ROOT:
                    self.roots.append((self.rid(pos), sub))
                pos += n + sum(n if u == "id" else u for u in ROOT_SKIP[sub])
            elif sub == 0x20:  # CLASS_DUMP
                cid = self.rid(pos)
                sup = self.rid(pos + n + 4)
                p = pos + n + 4 + 6 * n + 4
                (cp,) = struct.unpack_from(">H", d, p)
                p += 2
                for _ in range(cp):
                    t = d[p + 2]
                    p += 3 + self._skip_value(t)
                (sc,) = struct.unpack_from(">H", d, p)
                p += 2
                statics = []
                for _ in range(sc):
                    name, t = self.rid(p), d[p + n]
                    if t == 2:
                        statics.append((name, t, self.rid(p + n + 1)))
                    p += n + 1 + self._skip_value(t)
                (fc,) = struct.unpack_from(">H", d, p)
                p += 2
                fields = []
                for _ in range(fc):
                    fields.append((self.rid(p), d[p + n]))
                    p += n + 1
                self.classes[cid] = (sup, fields, statics)
                self.objects[cid] = (2, cid)
                pos = p
            elif sub == 0x21:  # INSTANCE_DUMP
                oid, cls = self.rid(pos), self.rid(pos + n + 4)
                (size,) = struct.unpack_from(">I", d, pos + 2 * n + 4)
                self.objects[oid] = (0, pos + 2 * n + 8)
                self.instance_class[oid] = cls
                pos += 2 * n + 8 + size
            elif sub == 0x22:  # OBJ_ARRAY_DUMP
                oid = self.rid(pos)
                (count,) = struct.unpack_from(">I", d, pos + n + 4)
                self.objects[oid] = (1, pos + n + 8 + n)
                self.instance_class[oid] = -count - 1  # Länge negativ kodiert (kein Klassenobjekt nötig)
                pos += n + 8 + n + count * n
            elif sub == 0x23:  # PRIM_ARRAY_DUMP
                (count,) = struct.unpack_from(">I", d, pos + n + 4)
                t = d[pos + n + 8]
                pos += n + 9 + count * PRIM_SIZE[t]
            elif sub == 0xC3:  # PRIMITIVE_ARRAY_NODATA
                pos += n + 9
            elif sub == 0xFE:  # HEAP_DUMP_INFO
                pos += 4 + n
            else:
                raise ValueError(f"unbekannter Unterrecord 0x{sub:02x} bei {pos - 1}")

    def name(self, oid: int) -> str:
        kind, _ = self.objects.get(oid, (None, 0))
        if kind == 2:
            return f"Klasse {self.class_names.get(oid, '?')}"
        if kind == 1:
            return f"Array[{-self.instance_class[oid] - 1}]"
        return self.class_names.get(self.instance_class.get(oid, 0), "?")

    def field_values(self, oid: int) -> list[tuple[str, int, int]]:
        """(Feldname, Typ, Rohwert) einer Instanz, über die Klassenhierarchie; Rohwert = Id bei Objekten."""
        _, pos = self.objects[oid]
        out = []
        cls = self.instance_class[oid]
        while cls and cls in self.classes:
            sup, fields, _ = self.classes[cls]
            for name, t in fields:
                if t == 2:
                    out.append((self.strings.get(name, "?"), t, self.rid(pos)))
                    pos += self.idsize
                else:
                    size = PRIM_SIZE[t]
                    out.append((self.strings.get(name, "?"), t, int.from_bytes(self.d[pos:pos + size], "big")))
                    pos += size
            cls = sup
        return out

    def is_reference(self, oid: int) -> bool:
        cls = self.instance_class.get(oid)
        while cls and cls in self.classes:
            if self.class_names.get(cls) == "java.lang.ref.Reference":
                return True
            cls = self.classes[cls][0]
        return False

    def refs(self, oid: int):
        """Ausgehende starke Verweise als (Ziel, Beschriftung)."""
        kind, pos = self.objects.get(oid, (None, 0))
        if kind == 2:
            for name, _, target in self.classes[oid][2]:
                if target:
                    yield target, f"static {self.strings.get(name, '?')}"
        elif kind == 1:
            for i in range(-self.instance_class[oid] - 1):
                target = self.rid(pos + i * self.idsize)
                if target:
                    yield target, f"[{i}]"
        elif kind == 0:
            weak = self.is_reference(oid)
            for name, t, value in self.field_values(oid):
                if t == 2 and value and not (weak and name == "referent"):
                    yield value, name


def find_paths(heap: Heap, class_name: str) -> list[tuple[int, list[str]]]:
    """Für jede beendete Instanz von [class_name] den kürzesten Weg von einer GC-Wurzel (Breitensuche)."""
    targets = {oid for oid, cls in heap.instance_class.items()
               if cls > 0 and heap.class_names.get(cls) == class_name
               and dict((n, v) for n, _, v in heap.field_values(oid)).get("mDestroyed") == 1}
    parent: dict[int, tuple[int, str] | None] = {}
    root_kind: dict[int, int] = {}
    queue = deque()
    for oid, kind in heap.roots:
        if oid in heap.objects and oid not in parent:
            parent[oid] = None
            root_kind[oid] = kind
            queue.append(oid)
    found = []
    while queue and len(found) < len(targets):
        cur = queue.popleft()
        if cur in targets:
            found.append(cur)
        for nxt, label in heap.refs(cur):
            if nxt in heap.objects and nxt not in parent:
                parent[nxt] = (cur, label)
                queue.append(nxt)
    result = []
    for t in found:
        steps = []
        cur = t
        while parent[cur] is not None:
            prev, label = parent[cur]
            steps.append(f"{heap.name(prev)} .{label} → {heap.name(cur)}")
            cur = prev
        kind = root_kind[cur]
        steps.append(f"Wurzel ({ROOT_NAMES.get(kind, hex(kind))}): {heap.name(cur)}")
        result.append((t, list(reversed(steps))))
    return result


def take(out: str) -> None:
    """Dump der laufenden App über dasselbe Gerät wie alle Werkzeuge (TS_ADB/TS_SERIAL) holen, erst wenn er fertig ist."""
    remote = "/data/local/tmp/ts-heap.hprof"
    found = subprocess.run(adb_cmd("shell", "pidof", PACKAGE), capture_output=True, text=True).stdout.split()
    if not found:
        raise SystemExit(f"{PACKAGE} läuft nicht")
    adb("shell", "rm", "-f", remote)
    adb("shell", "am", "dumpheap", found[0], remote)
    # dumpheap kehrt zurück, bevor die Datei fertig ist: warten, bis die Größe zweimal gleich und nicht 0 ist.
    last = -1
    for _ in range(120):
        time.sleep(1)
        # Solange dumpheap die Datei noch nicht angelegt hat, endet stat mit 1: als Größe 0 weiter warten.
        stat = subprocess.run(adb_cmd("shell", "stat", "-c", "%s", remote), capture_output=True, text=True)
        if stat.returncode != 0 and "No such file" not in stat.stderr + stat.stdout:
            raise SystemExit(f"Größe des Heap-Dumps nicht lesbar: {(stat.stderr or stat.stdout).strip()}")
        size = int((stat.stdout.strip() or "0").split()[0]) if stat.returncode == 0 else 0
        if size > 0 and size == last:
            break
        last = size
    else:
        raise SystemExit("Heap-Dump wurde nicht fertig")
    adb("pull", remote, out)
    print(f"Dump: {out}")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("dump")
    ap.add_argument("--class", dest="cls", default="de.ctreitges.locuscraft.MainActivity")
    ap.add_argument("--take", action="store_true", help="zuerst den Dump der laufenden App holen")
    args = ap.parse_args(argv)
    if args.take:
        take(args.dump)
    with open(args.dump, "rb") as f, mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ) as data:
        heap = Heap(data)
        paths = find_paths(heap, args.cls)
        print(f"{len(paths)} beendete {args.cls} festgehalten")
        for oid, steps in paths[:3]:
            print(f"--- Objekt 0x{oid:x}")
            for s in steps:
                print("  " + s)
    return 1 if paths else 0


if __name__ == "__main__":
    sys.exit(main())
