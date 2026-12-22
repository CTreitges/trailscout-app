"""Schreibt den Baum des aktuellen Commits ohne die Pfade aus tools/public_exclude.txt in einen leeren Ordner.

Aufruf: python3 tools/public_export.py <zielordner>
Gelesen wird nur aus Git (HEAD), nie aus dem Arbeitsordner: Unversioniertes und nicht Committetes kommt nicht mit.
Der Zielordner muss neu oder leer sein und außerhalb des Repos liegen; er wird nie geleert.
Exit 0 = geschrieben, 1 = abgebrochen (Meldung auf stderr).
"""
import argparse
import os
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
EXCLUDE_FILE = "tools/public_exclude.txt"


class ExportError(Exception):
    pass


def git(repo: Path, *args: str, stdin: bytes | None = None) -> bytes:
    result = subprocess.run(["git", "-C", str(repo), *args], input=stdin, capture_output=True)
    if result.returncode != 0:
        raise ExportError(f"git {args[0]}: {result.stderr.decode(errors='replace').strip()}")
    return result.stdout


def parse_excludes(text: str) -> list[str]:
    lines = [line.strip() for line in text.splitlines()]
    return [line for line in lines if line and not line.startswith("#")]


def is_excluded(path: str, excludes: list[str]) -> bool:
    # Ein Ordner gilt auch ohne / am Ende: sonst käme er wegen eines Tippfehlers vollständig mit.
    return any(path == e or path.startswith(e.rstrip("/") + "/") for e in excludes)


def committed_files(repo: Path) -> list[tuple[str, str, str]]:
    """(Modus, Blob, Pfad) jeder Datei in HEAD."""
    entries = []
    for entry in git(repo, "ls-tree", "-r", "-z", "HEAD").split(b"\0")[:-1]:
        meta, path = entry.split(b"\t", 1)
        mode, _, blob = meta.decode().split()
        entries.append((mode, blob, os.fsdecode(path)))
    return entries


def read_blobs(repo: Path, blobs: list[str]) -> list[bytes]:
    out = git(repo, "cat-file", "--batch", stdin="".join(f"{b}\n" for b in blobs).encode())
    contents, pos = [], 0
    for _ in blobs:
        end = out.index(b"\n", pos)
        size = int(out[pos:end].split()[2])
        contents.append(out[end + 1:end + 1 + size])
        pos = end + 1 + size + 1
    return contents


def check_target(repo: Path, target: Path) -> None:
    if target.resolve().is_relative_to(repo.resolve()):
        raise ExportError(f"Zielordner {target} liegt im Repo; bitte einen Ordner außerhalb nennen")
    if target.exists() and not target.is_dir():
        raise ExportError(f"Ziel {target} ist kein Ordner")
    if target.is_dir() and any(target.iterdir()):
        raise ExportError(f"Zielordner {target} ist nicht leer; er wird nicht geleert, bitte einen neuen nennen")


def export(repo: Path, target: Path) -> tuple[int, int]:
    """Schreibt den Baum und gibt Dateizahl und Bytes zurück."""
    if Path(os.fsdecode(git(repo, "rev-parse", "--show-toplevel")).rstrip("\n")).resolve() != repo.resolve():
        raise ExportError(f"{repo} ist nicht die Wurzel eines Git-Repos")
    check_target(repo, target)
    excludes = parse_excludes(git(repo, "show", f"HEAD:{EXCLUDE_FILE}").decode("utf-8"))
    files = [f for f in committed_files(repo) if not is_excluded(f[2], excludes)]
    # Verknüpfungen und Submodule könnten auf Ausgeschlossenes zeigen; das Repo hat keine.
    special = [path for mode, _, path in files if mode not in ("100644", "100755")]
    if special:
        raise ExportError(f"Weder Datei noch ausführbare Datei: {', '.join(special)}")
    contents = read_blobs(repo, [blob for _, blob, _ in files])
    target.mkdir(parents=True, exist_ok=True)
    for (mode, _, path), content in zip(files, contents):
        out = target / path
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_bytes(content)
        out.chmod(0o755 if mode == "100755" else 0o644)
    return len(files), sum(map(len, contents))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("target", type=Path, metavar="zielordner")
    args = parser.parse_args(argv)
    try:
        count, size = export(REPO, args.target)
        commit = git(REPO, "rev-parse", "--short", "HEAD").decode().strip()
    except (ExportError, OSError) as err:
        print(f"Abbruch: {err}", file=sys.stderr)
        return 1
    print(f"ok: {count} Dateien, {size / 2**20:.1f} MiB aus {commit} nach {args.target}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
