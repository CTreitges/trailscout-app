"""Vorprüfung vor Container-Arbeit: fremde Mock-GPS-/scrcpy-Prozesse, Gerät erreichbar, Bestand.

  python3 tools/container/preflight.py [--allow PID ...]

Exit 1, wenn ein fremder Prozess läuft (Vorfall M2b 02.12.: alte Mock-Schleife aus M2a hielt den Standort fest)
oder das Gerät nicht antwortet. Prozesse, die der laufende Schritt selbst gestartet hat, per --allow freigeben.
Einspeise-Schleifen erkennt die Prüfung auch ohne passenden Namen: Sie beobachtet rund 2,5 s lang, ob ein Prozess
wiederholt `set-test-provider-location` startet (Vorfall 08.12.: verwaiste Schleife aus einem Skript „waittest.sh“).
"""
import argparse
import os
import re
import sqlite3
import subprocess
import sys
import tarfile
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import count  # noqa: E402
from common import adb  # noqa: E402

# Host-Prozesse, die den Standort oder die Eingabe im Container steuern.
FOREIGN = re.compile(r"mock_gps|drive\.(py|sh)|follow_check\.py|scrcpy|twofinger\.py")
FEED = "set-test-provider-location"
LONG_LIVED = 4  # ab so vielen Stichproben mit derselben PID gilt ein Prozess als Schleife (ein Aufruf dauert < 0,3 s)


def foreign_processes(allow: set[int]) -> list[str]:
    # -ww: ganze Befehlszeile; sonst kürzt ps auf COLUMNS (CI: 80) und „mock_gps.sh“ am Ende fällt weg.
    out = subprocess.run(["ps", "-eww", "-o", "pid=,args="], capture_output=True, text=True, check=True).stdout
    own = {os.getpid(), os.getppid()}
    hits = []
    for line in out.splitlines():
        pid_text, _, cmd = line.strip().partition(" ")
        pid = int(pid_text)
        if pid in own or pid in allow or "preflight.py" in cmd:
            continue
        if FOREIGN.search(cmd):
            hits.append(f"{pid} {cmd[:120]}")
    return hits


def feed_loops(allow: set[int], samples: int = 12, pause: float = 0.2) -> list[str]:
    """
    Prozesse, die in der Beobachtungszeit `… set-test-provider-location` ausführen. Gemeldet wird die Schleife: der
    Elternprozess eines kurzlebigen Aufrufs, oder der Prozess selbst, wenn er den Text in der eigenen Befehlszeile
    trägt und über [LONG_LIVED] Stichproben lebt (Einzeiler `bash -c 'while …'`).
    """
    own = {os.getpid(), os.getppid()}
    seen: dict[int, int] = {}
    last: dict[int, tuple[int, str, str]] = {}  # PID → (Eltern-PID, Befehlszeile, Befehlszeile des Elternprozesses)
    for n in range(samples):
        if n:
            time.sleep(pause)
        out = subprocess.run(["ps", "-eww", "-o", "pid=,ppid=,args="], capture_output=True, text=True, check=True).stdout
        table = {}
        for line in out.splitlines():
            pid_text, ppid_text, *cmd = line.split(None, 2)
            table[int(pid_text)] = (int(ppid_text), cmd[0] if cmd else "")
        for pid, (ppid, cmd) in table.items():
            if FEED not in cmd or "preflight.py" in cmd or pid in own | allow or ppid in allow:
                continue
            seen[pid] = seen.get(pid, 0) + 1
            last[pid] = (ppid, cmd, table.get(ppid, (0, "?"))[1])
    hits: dict[int, str] = {}
    for pid, (ppid, cmd, parent_cmd) in last.items():
        if seen[pid] >= LONG_LIVED:
            hits[pid] = cmd
        elif FEED not in parent_cmd and ppid not in own:  # mit FEED ist der Elternprozess Hülle oder selbst die Schleife
            hits[ppid] = parent_cmd
    return [f"{pid} {cmd[:120]} (setzt laufend den Standort)" for pid, cmd in hits.items()]


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--allow", type=int, nargs="*", default=[])
    args = ap.parse_args(argv)
    hits = foreign_processes(set(args.allow))
    named = {hit.split(" ", 1)[0] for hit in hits}
    hits += [hit for hit in feed_loops(set(args.allow)) if hit.split(" ", 1)[0] not in named]
    print(f"fremde Prozesse: {len(hits)}")
    for hit in hits:
        print(f"  {hit}")
    try:
        state = adb("get-state").strip()
    except subprocess.CalledProcessError as err:
        print(f"Gerät nicht erreichbar: {err.stderr.decode(errors='replace').strip()}")
        return 1
    print(f"Gerät: {state}")
    try:
        count.main([])
    except (subprocess.CalledProcessError, RuntimeError, sqlite3.DatabaseError, tarfile.TarError) as err:
        print(f"Bestand nicht lesbar: {err}")
        return 1
    return 1 if hits or state != "device" else 0


if __name__ == "__main__":
    sys.exit(main())
