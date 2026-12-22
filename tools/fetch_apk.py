"""Holt die APK fürs Handy — nur aus dem neuesten grünen Build-Lauf auf main (TS-SEC-05).

`gh run download -n app-debug` ohne Lauf-Id nimmt das neueste Artefakt irgendeines Zweigs, also auch das eines offenen
PR. Dieses Werkzeug fragt deshalb zuerst den neuesten erfolgreichen push-Lauf auf main ab, prüft die Antwort selbst noch
einmal und lädt dann genau diesen Lauf. Die APK landet erst im Zielordner, wenn apk_check.py Signatur, Paket und Fassung
bestätigt und die App nicht debuggable ist (sonst wären die Daten per USB auslesbar, TS-SEC-04).

Aufruf: python3 tools/fetch_apk.py [--dir ORDNER]   (Standard: apk-main-<Commit-Kürzel> im aktuellen Ordner)
        python3 tools/fetch_apk.py --debug          Entwickler-Fassung für den Container, nie fürs Handy
gh-Pfad aus TS_GH (Standard gh), damit die Tests ein gefälschtes gh einsetzen können.
Exit 0 = APK geladen und geprüft, 1 = kein passender Lauf, Zielordner belegt, gh oder Android-SDK fehlt, gh-Fehler,
APK abgelehnt.
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from apk_check import CheckFailed, check_apk

# Die einzige Quelle: Der Laufzähler dieses Repos ist der versionCode (docs/setup.md §5).
REPO = "CTreitges/trailscout-app"
WORKFLOW = "Build"
BRANCH = "main"
RELEASE_ARTIFACT = "app-release"
DEBUG_ARTIFACT = "app-debug"


def gh(*args: str) -> str:
    """gh-Aufruf; Fehler → CalledProcessError mit stderr."""
    return subprocess.run([os.environ.get("TS_GH", "gh"), *args], check=True, capture_output=True, text=True, encoding="utf-8").stdout


def newest_green_main_run() -> dict:
    """Neuester erfolgreicher push-Lauf auf main; SystemExit, wenn es keinen gibt oder die Antwort nicht passt."""
    listed = gh(
        "run", "list", "-R", REPO, "--workflow", WORKFLOW, "--branch", BRANCH, "--event", "push", "--status", "success",
        "--limit", "1", "--json", "databaseId,headSha,headBranch,event,conclusion,number",
    )
    runs = json.loads(listed)
    if not runs:
        raise SystemExit(f"Kein grüner {WORKFLOW}-Lauf auf {BRANCH} gefunden. Nichts geladen.")
    run = runs[0]
    # Nicht auf die Filter von gh verlassen: ein PR-Lauf oder ein roter Lauf darf nie durchrutschen.
    wanted = {"headBranch": BRANCH, "event": "push", "conclusion": "success"}
    wrong = {key: run.get(key) for key, value in wanted.items() if run.get(key) != value}
    if wrong or not all(run.get(key) for key in ("databaseId", "headSha", "number")):
        raise SystemExit(f"Der gemeldete Lauf ist kein grüner push-Lauf auf {BRANCH}: {wrong or run}. Nichts geladen.")
    return run


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--dir", type=Path, help="Zielordner (muss leer sein oder fehlen)")
    parser.add_argument("--debug", action="store_true", help="Entwickler-Fassung für den Container statt der Endfassung")
    args = parser.parse_args(argv)
    artifact = DEBUG_ARTIFACT if args.debug else RELEASE_ARTIFACT
    try:
        run = newest_green_main_run()
        sha = run["headSha"]
        target = args.dir or Path(f"apk-{BRANCH}-{sha[:7]}")
        if target.exists() and any(target.iterdir()):
            raise SystemExit(
                f"Zielordner {target} ist nicht leer. Nichts geladen (sonst läge dort eine alte APK daneben). "
                "Den Ordner leeren oder mit --dir einen anderen wählen."
            )
        tip = gh("api", f"repos/{REPO}/commits/{BRANCH}", "--jq", ".sha").strip()
        print(f"Lauf {run['databaseId']} ({BRANCH}, push, success), Commit {sha}")
        if tip != sha:
            print(f"Hinweis: {BRANCH} steht auf {tip[:7]}, dafür gibt es noch keinen grünen Lauf. Geladen wird der geprüfte Stand {sha[:7]}.")
        target.parent.mkdir(parents=True, exist_ok=True)
        # Erst in einen Zwischenordner: eine abgelehnte APK soll nirgends liegen bleiben, wo sie jemand installiert.
        with tempfile.TemporaryDirectory(prefix=".apk-", dir=target.parent) as unchecked:
            gh("run", "download", str(run["databaseId"]), "-R", REPO, "-n", artifact, "-D", unchecked)
            found = sorted(Path(unchecked).glob("*.apk"))
            if len(found) != 1:
                raise SystemExit(f"Im Artefakt {artifact} von Lauf {run['databaseId']} liegen {len(found)} APKs statt einer.")
            result = check_apk(found[0], run["number"], sha, debug=args.debug)
            target.mkdir(exist_ok=True)
            apk = target / found[0].name
            shutil.move(found[0], apk)
    except subprocess.CalledProcessError as e:
        print(f"gh-Fehler ({' '.join(e.cmd[1:3])}): {(e.stderr or '').strip()}", file=sys.stderr)
        return 1
    except CheckFailed as e:
        print(f"APK abgelehnt, nichts abgelegt: {e}", file=sys.stderr)
        return 1
    except OSError as e:  # gh nicht im PATH (nicht-interaktive Shell: ~/.local/bin fehlt), Zielordner ist eine Datei
        print(f"Fehler: {e}. Liegt gh im PATH (sonst TS_GH setzen)?", file=sys.stderr)
        return 1
    except SystemExit as e:
        print(e, file=sys.stderr)
        return 1
    print(f"{apk}  sha256 {hashlib.sha256(apk.read_bytes()).hexdigest()}")
    print(f"Geprüft: {result}")
    if args.debug:
        print("Nur für den Container, nicht aufs Handy: diese Fassung ist per USB auslesbar.")
    print(f"ok: APK aus dem neuesten grünen {BRANCH}-Lauf geladen")
    return 0


if __name__ == "__main__":
    sys.exit(main())
