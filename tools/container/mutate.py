"""Mutationstest als Rot-Nachweis: je Mutation einen gezielten Fehler einbauen, Tests laufen lassen, Datei zurück.

  python3 tools/container/mutate.py <mutationen.tsv> --test "<befehl>" [--only <name> ...] [--repo DIR]

Mutationsdatei: je Zeile „name<TAB>datei (relativ zum Repo)<TAB>suchtext<TAB>ersatz“, `#` = Kommentar. Der
Testbefehl läuft im Repo-Ordner; Exit ≠ 0 heißt „rot“ (Mutation erkannt), Exit 0 heißt „ÜBERLEBT“ (Testlücke).
--only prüft nur die genannten Mutationen (Vorfall M2b 02.12.: ein Volllauf von ~10 min, um eine Mutation zu prüfen).
Vorher läuft der Testbefehl einmal ohne Mutation; ist er da schon rot (Tippfehler, kaputter Stand), Exit 2.
Die Datei wird byte-genau wiederhergestellt, auch bei Strg+C und SIGTERM (Tool-Timeout); nur SIGKILL lässt sich nicht
abfangen — danach `git diff` prüfen. Exit 1, wenn eine Mutation überlebt oder ihr Suchtext fehlt.
"""
import argparse
import signal
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path


@dataclass
class Mutation:
    name: str
    file: str
    search: str
    replace: str


def read_mutations(path: Path) -> list[Mutation]:
    mutations = []
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) != 4:
            raise SystemExit(f"{path}:{n}: erwartet 4 Spalten (name, datei, suchtext, ersatz), gefunden {len(parts)}")
        mutations.append(Mutation(*parts))
    return mutations


def tests_fail(repo: Path, test_cmd: str) -> bool:
    return subprocess.run(test_cmd, shell=True, cwd=repo, capture_output=True).returncode != 0


def run_one(mutation: Mutation, repo: Path, test_cmd: str) -> tuple[str, float]:
    target = repo / mutation.file
    original = target.read_bytes()  # Bytes: Zeilenenden (CRLF) bleiben beim Zurückschreiben erhalten
    search, replace = mutation.search.encode("utf-8"), mutation.replace.encode("utf-8")
    if search not in original:
        return "SUCHTEXT FEHLT", 0.0
    started = time.monotonic()
    try:
        target.write_bytes(original.replace(search, replace, 1))
        failed = tests_fail(repo, test_cmd)
    finally:
        target.write_bytes(original)
    return ("rot" if failed else "ÜBERLEBT"), time.monotonic() - started


def stop_on_sigterm(signum, frame):
    raise SystemExit(f"abgebrochen (Signal {signum}), Datei wiederhergestellt")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("mutations", type=Path)
    ap.add_argument("--test", required=True, help="Testbefehl, läuft im Repo-Ordner")
    ap.add_argument("--only", nargs="+", default=[])
    ap.add_argument("--repo", type=Path, default=Path(__file__).resolve().parents[2])
    args = ap.parse_args(argv)
    mutations = read_mutations(args.mutations)
    if args.only:
        unknown = set(args.only) - {m.name for m in mutations}
        if unknown:
            raise SystemExit(f"unbekannte Mutation: {', '.join(sorted(unknown))}")
        mutations = [m for m in mutations if m.name in args.only]
    signal.signal(signal.SIGTERM, stop_on_sigterm)
    started = time.monotonic()
    if tests_fail(args.repo, args.test):
        print("Testbefehl ist schon ohne Mutation rot — erst den Stand bzw. den Befehl reparieren")
        return 2
    bad = 0
    for mutation in mutations:
        verdict, seconds = run_one(mutation, args.repo, args.test)
        bad += verdict != "rot"
        print(f"{mutation.name}: {verdict} ({seconds:.0f} s)", flush=True)
    print(f"{len(mutations) - bad}/{len(mutations)} rot in {time.monotonic() - started:.0f} s")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
