"""Bestand der Container-App zählen (nur lesen: DB-Kopie per `run-as cat`).

  python3 tools/container/count.py [--out datei] [--compare datei]

Ausgabe je Tabelle „name|anzahl“, dazu „symbol <art>|anzahl“ für Punkte. --compare: Exit 1, wenn der Bestand von der
Datei abweicht (Datenerhalt vor/nach einem Update).
"""
import argparse
import io
import sqlite3
import sys
import tarfile
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from common import PACKAGE, adb  # noqa: E402

DB_FILES = ("locuscraft.db", "locuscraft.db-wal", "locuscraft.db-shm")
SKIP_PREFIXES = ("sqlite_", "android_", "room_")


def copy_db(target: Path) -> Path:
    """DB samt vorhandener -wal/-shm in EINEM tar-Aufruf kopieren (gleicher Stand; `exec-out cat` würde
    Fehlertext fehlender Dateien in die Kopie schreiben)."""
    present = set(adb("shell", "run-as", PACKAGE, "ls", "databases").split())
    names = [f"databases/{n}" for n in DB_FILES if n in present]
    if DB_FILES[0] not in present:
        raise RuntimeError(f"keine Datenbank {DB_FILES[0]} in der App")
    raw = adb("exec-out", "run-as", PACKAGE, "tar", "-cf", "-", *names, binary=True)
    with tarfile.open(fileobj=io.BytesIO(raw)) as tar:
        for member in tar.getmembers():
            (target / Path(member.name).name).write_bytes(tar.extractfile(member).read())
    return target / DB_FILES[0]


def quote(name: str) -> str:
    return '"' + name.replace('"', '""') + '"'


def count_rows(db: Path) -> list[str]:
    con = sqlite3.connect(f"file:{db}?mode=ro", uri=True)
    try:
        tables = [r[0] for r in con.execute("select name from sqlite_master where type='table' order by name")]
        lines = [f"{t}|{con.execute(f'select count(*) from {quote(t)}').fetchone()[0]}"
                 for t in tables if not t.startswith(SKIP_PREFIXES)]
        if "point" in tables and "symbol" in [r[1] for r in con.execute("pragma table_info(point)")]:
            lines += [f"symbol {s}|{n}" for s, n in
                      con.execute("select symbol, count(*) from point group by symbol order by symbol")]
        return lines
    finally:
        con.close()


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--out", type=Path)
    ap.add_argument("--compare", type=Path)
    args = ap.parse_args(argv)
    with tempfile.TemporaryDirectory(prefix="ts-count-") as tmp:
        lines = count_rows(copy_db(Path(tmp)))
    text = "\n".join(lines) + "\n"
    print(text, end="")
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    if args.compare:
        before = args.compare.read_text(encoding="utf-8")
        if before != text:
            print(f"ABWEICHUNG gegen {args.compare}", file=sys.stderr)
            return 1
        print(f"gleich wie {args.compare}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
