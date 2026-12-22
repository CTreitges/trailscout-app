"""Tests der Container-Werkzeuge mit gefälschtem adb (die CI hat keinen Container).

Das falsche adb (TS_ADB) beantwortet die Aufrufe aus Dateien in FAKE_ADB_DIR und schreibt jeden Aufruf nach calls.log.
"""
import hashlib
import os
import sqlite3
import subprocess
import sys
import textwrap
import time
from pathlib import Path

import pytest

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
import common  # noqa: E402
import count  # noqa: E402
import drive  # noqa: E402
import follow_check  # noqa: E402
import frames  # noqa: E402
import import_watch  # noqa: E402
import mutate  # noqa: E402
import photos_check  # noqa: E402
import preflight  # noqa: E402
import same  # noqa: E402
import snap  # noqa: E402
import startup  # noqa: E402
import twofinger  # noqa: E402
import ui  # noqa: E402

PNG = b"\x89PNG\r\n\x1a\n" + b"\0" * 16
FAKE_ADB = textwrap.dedent('''\
    #!/usr/bin/env python3
    # Verhält sich wie das echte adb gegen Redroid (02.12. geprüft): exec-out mischt Fehlertext in stdout und endet
    # mit 0, shell gibt den Exit-Code weiter, `pm path` ohne Paket endet mit 1.
    import io, os, sys, tarfile
    from pathlib import Path
    d = Path(os.environ["FAKE_ADB_DIR"])
    args = sys.argv[3:]  # ohne "-s <serial>"
    with open(d / "calls.log", "a", encoding="utf-8") as log:
        log.write(" ".join(args) + "\\n")
    out = sys.stdout.buffer
    if args[:1] == ["get-state"]:
        out.write(b"device\\n")
    elif args[:3] == ["shell", "pm", "path"]:
        if (d / "not_installed").exists():
            sys.exit(1)
        out.write(b"package:/data/app/x/base.apk\\n")
    elif args[:2] == ["shell", "sha256sum"]:
        out.write((d / "apk_sha").read_bytes() + b"  /data/app/x/base.apk\\n")
    elif args[:3] == ["exec-out", "screencap", "-p"]:
        out.write((d / "screen.png").read_bytes())
    elif args[:2] == ["shell", "run-as"] and args[3:] == ["ls", "databases"]:
        if (d / "not_installed").exists():
            sys.stderr.write("run-as: unknown package\\n")
            sys.exit(1)
        out.write("\\n".join(sorted(p.name for p in d.glob("locuscraft.db*"))).encode() + b"\\n")
    elif args[:2] == ["exec-out", "run-as"] and args[3] == "cat":
        f = d / Path(args[-1]).name
        out.write(f.read_bytes() if f.exists() else f"cat: {args[-1]}: No such file or directory\\n".encode())
    elif args[:2] == ["exec-out", "run-as"] and args[3:5] == ["tar", "-cf"]:
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode="w") as tar:
            for name in args[6:]:
                tar.add(d / Path(name).name, arcname=name)
        out.write(buf.getvalue())
    elif args[:3] == ["shell", "uiautomator", "dump"]:
        if (d / "ui_dump_error").exists():
            out.write(b"ERROR: could not get idle state.\\n")
        else:
            out.write(b"UI hierchary dumped to: /sdcard/ui.xml\\n")
    elif args[:3] == ["exec-out", "cat", "/sdcard/ui.xml"]:
        out.write((d / "ui.xml").read_bytes())
    elif args[:2] == ["shell", "pidof"]:
        if (d / "not_running").exists():
            sys.exit(1)
        out.write(b"4711\\n")
    elif args[:2] == ["shell", "stat"]:
        sizes = (d / "dump_sizes").read_text().split()
        (d / "dump_sizes").write_text(" ".join(sizes[1:] or sizes))
        if sizes[0] == "missing":  # dumpheap hat die Datei noch nicht angelegt
            sys.stderr.write(f"stat: '{args[-1]}': No such file or directory\\n")
            sys.exit(1)
        if sizes[0] == "offline":
            sys.stderr.write("error: device offline\\n")
            sys.exit(1)
        out.write(sizes[0].encode() + b"\\n")
    elif args[:1] == ["pull"]:
        Path(args[2]).write_bytes((d / "heap.hprof").read_bytes())
    elif args[:2] == ["shell", "run-as"] and args[3:] == ["ls", "files/oam"]:
        if (d / "not_installed").exists():
            sys.stderr.write("run-as: unknown package\\n")
            sys.exit(1)
        if (d / "oam_missing").exists():
            sys.stderr.write("ls: files/oam: No such file or directory\\n")
            sys.exit(1)
        out.write((d / "oam_ls").read_bytes() if (d / "oam_ls").exists() else b"")
    elif args[:1] == ["logcat"] and "-d" in args:
        out.write((d / "logcat.txt").read_bytes() if (d / "logcat.txt").exists() else b"")
''')


@pytest.fixture
def fake_adb(tmp_path, monkeypatch):
    d = tmp_path / "adb"
    d.mkdir()
    exe = d / "adb"
    exe.write_text(FAKE_ADB, encoding="utf-8")
    exe.chmod(0o755)
    (d / "apk_sha").write_text("a" * 64, encoding="utf-8")
    (d / "screen.png").write_bytes(PNG)
    monkeypatch.setenv("TS_ADB", str(exe))
    monkeypatch.setenv("FAKE_ADB_DIR", str(d))
    return d


def make_db(path: Path, tracks: int, points: int) -> None:
    con = sqlite3.connect(path)
    con.execute("create table track (id integer)")
    con.execute("create table point (id integer, symbol text)")
    con.execute("create table room_master_table (id integer)")
    con.executemany("insert into track values (?)", [(i,) for i in range(tracks)])
    con.executemany("insert into point values (?, ?)", [(i, "flag" if i % 2 else "pin") for i in range(points)])
    con.commit()
    con.close()


def calls(d: Path) -> list[str]:
    return (d / "calls.log").read_text(encoding="utf-8").splitlines()


# --- count -------------------------------------------------------------------------------------------------------

def test_count_lists_tables_and_symbols_without_room_tables(fake_adb, capsys):
    make_db(fake_adb / "locuscraft.db", tracks=3, points=5)
    assert count.main([]) == 0
    out = capsys.readouterr().out.splitlines()
    assert out == ["point|5", "track|3", "symbol flag|2", "symbol pin|3"]


def test_count_only_reads_from_the_device(fake_adb):
    make_db(fake_adb / "locuscraft.db", tracks=1, points=1)
    count.main([])
    read_only = (f"shell run-as {common.PACKAGE} ls databases", f"exec-out run-as {common.PACKAGE} tar -cf - ")
    assert all(c.startswith(read_only) for c in calls(fake_adb))


def test_count_without_wal_files_counts_from_the_database(fake_adb, capsys):
    """Review PR #34: ohne -wal/-shm schrieb `exec-out cat` Fehlertext in die Kopie."""
    make_db(fake_adb / "locuscraft.db", tracks=2, points=1)
    assert count.main([]) == 0
    assert "track|2" in capsys.readouterr().out


def test_count_quotes_table_names_that_are_sql_keywords(fake_adb, capsys):
    make_db(fake_adb / "locuscraft.db", tracks=1, points=1)
    con = sqlite3.connect(fake_adb / "locuscraft.db")
    con.execute('create table "group" (id integer)')
    con.execute('insert into "group" values (1)')
    con.commit()
    con.close()
    assert count.main([]) == 0
    assert "group|1" in capsys.readouterr().out


def test_count_compare_detects_a_changed_inventory(fake_adb, tmp_path):
    make_db(fake_adb / "locuscraft.db", tracks=2, points=2)
    before = tmp_path / "before.txt"
    assert count.main(["--out", str(before)]) == 0
    assert count.main(["--compare", str(before)]) == 0
    con = sqlite3.connect(fake_adb / "locuscraft.db")
    con.execute("delete from track where id = 0")
    con.commit()
    con.close()
    assert count.main(["--compare", str(before)]) == 1


# --- snap and photos_check ---------------------------------------------------------------------------------------

@pytest.fixture
def screens(tmp_path, monkeypatch):
    s = tmp_path / "screens"
    monkeypatch.setattr(common, "SCREENS", s)
    monkeypatch.setattr(common, "MANIFEST", s / "manifest.tsv")
    return s


def test_snap_stores_photo_with_installed_apk(fake_adb, screens):
    assert snap.main(["ts9", "map"]) == 0
    assert (screens / "ts9-map.png").read_bytes() == PNG
    name, sha, photo_sha, stamp = (screens / "manifest.tsv").read_text(encoding="utf-8").strip().split("\t")
    assert (name, sha) == ("ts9-map.png", "a" * 64)
    assert photo_sha == hashlib.sha256(PNG).hexdigest()
    assert stamp.endswith("Z")


def test_snap_replaces_the_manifest_line_of_a_retaken_photo(fake_adb, screens):
    snap.main(["ts9", "map"])
    (fake_adb / "apk_sha").write_text("b" * 64, encoding="utf-8")
    snap.main(["ts9", "map"])
    lines = (screens / "manifest.tsv").read_text(encoding="utf-8").splitlines()
    assert len(lines) == 1 and lines[0].split("\t")[1] == "b" * 64


def test_snap_refuses_non_png(fake_adb, screens):
    (fake_adb / "screen.png").write_bytes(b"error: closed")
    assert snap.main(["ts9", "map"]) == 1
    assert not (screens / "ts9-map.png").exists()


def test_photos_check_accepts_photos_of_the_installed_apk(fake_adb, screens):
    snap.main(["ts9", "map"])
    snap.main(["ts9", "library"])
    assert photos_check.main([str(screens / "ts9-map.png"), str(screens / "ts9-library.png")]) == 0


def test_photos_check_flags_a_photo_from_an_older_apk(fake_adb, screens, capsys):
    snap.main(["ts9", "library"])
    (fake_adb / "apk_sha").write_text("c" * 64, encoding="utf-8")  # Review-Fix installiert
    snap.main(["ts9", "map"])
    code = photos_check.main([str(screens / "ts9-map.png"), str(screens / "ts9-library.png")])
    assert code == 1
    out = capsys.readouterr().out
    assert "VERALTET ts9-library.png" in out and "ts9-map.png" not in out.split("VERALTET", 1)[1]


def test_photos_check_flags_a_photo_overwritten_after_snap(fake_adb, screens, capsys):
    """Review PR #34: das Manifest kannte nur den Namen; ein später überschriebenes Foto ging durch."""
    snap.main(["ts9", "map"])
    (screens / "ts9-map.png").write_bytes(PNG + b"anderer Stand")
    assert photos_check.main([str(screens / "ts9-map.png")]) == 1
    assert "VERALTET ts9-map.png" in capsys.readouterr().out


def test_snap_without_installed_app_stops_cleanly_and_writes_nothing(fake_adb, screens):
    (fake_adb / "not_installed").write_text("", encoding="utf-8")
    with pytest.raises(SystemExit, match="nicht installiert"):
        snap.main(["ts9", "map"])
    assert not (screens / "ts9-map.png").exists()


def test_photos_check_flags_a_photo_missing_from_the_manifest(screens, tmp_path):
    screens.mkdir()
    (screens / "manual.png").write_bytes(PNG)
    assert photos_check.main(["--apk-sha", "a" * 64, str(screens / "manual.png")]) == 1


# --- preflight ---------------------------------------------------------------------------------------------------

def test_preflight_finds_a_leftover_mock_gps_loop():
    proc = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)", "mock_gps.sh"])
    try:
        assert any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes(set()))
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes({proc.pid}))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_finds_a_long_command_line_with_narrow_terminal(monkeypatch):
    """CI PR #34: mit COLUMNS=80 kürzte `ps` die Befehlszeile vor „mock_gps.sh“ ab."""
    monkeypatch.setenv("COLUMNS", "80")
    proc = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)", "x" * 100, "mock_gps.sh"])
    try:
        assert any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes(set()))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_ignores_unrelated_processes():
    proc = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)", "harmless"])
    try:
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes(set()))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_finds_a_feed_loop_with_any_name(tmp_path):
    """Vorfall 08.12.: verwaiste Schleife aus einem Skript namens waittest.sh setzte jede Sekunde den Standort."""
    script = tmp_path / "waittest.sh"
    script.write_text("while true; do sh -c 'sleep 0.3; : set-test-provider-location gps'; done\n", encoding="utf-8")
    proc = subprocess.Popen(["bash", str(script)])
    try:
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes(set()))
        assert any(h.startswith(f"{proc.pid} ") and "waittest.sh" in h for h in preflight.feed_loops(set()))
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.feed_loops({proc.pid}))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_names_a_one_line_feed_loop_itself():
    """/code-review PR #42: steht der Text schon in der Schleife (`bash -c 'while …'`), ist sie der Treffer, nicht ihr Starter."""
    proc = subprocess.Popen(["bash", "-c", "while true; do sh -c 'sleep 0.3; : set-test-provider-location gps'; done"])
    try:
        hits = preflight.feed_loops(set())
        assert any(h.startswith(f"{proc.pid} ") for h in hits)
        assert not any(h.startswith(f"{os.getpid()} ") for h in hits)
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.feed_loops({proc.pid}))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_knows_follow_check_by_name():
    proc = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)", "tools/container/follow_check.py"])
    try:
        assert any(h.startswith(f"{proc.pid} ") for h in preflight.foreign_processes(set()))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_lists_a_process_only_once(fake_adb, monkeypatch, capsys):
    make_db(fake_adb / "locuscraft.db", tracks=1, points=1)
    monkeypatch.setattr(preflight, "foreign_processes", lambda allow: ["123 python3 drive.py route r.txt --loop"])
    monkeypatch.setattr(preflight, "feed_loops", lambda allow: ["123 python3 drive.py route r.txt --loop (setzt laufend den Standort)"])
    assert preflight.main([]) == 1
    assert "fremde Prozesse: 1\n" in capsys.readouterr().out


def test_preflight_feed_loops_ignores_unrelated_processes():
    proc = subprocess.Popen(["bash", "-c", "while true; do sh -c 'sleep 0.3; : harmless'; done"])
    try:
        assert not any(h.startswith(f"{proc.pid} ") for h in preflight.feed_loops(set(), samples=4))
    finally:
        proc.kill()
        proc.wait()


def test_preflight_exit_code_follows_foreign_processes(fake_adb, monkeypatch):
    make_db(fake_adb / "locuscraft.db", tracks=1, points=1)
    monkeypatch.setattr(preflight, "foreign_processes", lambda allow: [])
    monkeypatch.setattr(preflight, "feed_loops", lambda allow: [])
    assert preflight.main([]) == 0
    monkeypatch.setattr(preflight, "foreign_processes", lambda allow: ["123 mock_gps.sh start"])
    assert preflight.main([]) == 1
    monkeypatch.setattr(preflight, "foreign_processes", lambda allow: [])
    monkeypatch.setattr(preflight, "feed_loops", lambda allow: ["123 bash waittest.sh (setzt laufend den Standort)"])
    assert preflight.main([]) == 1


def test_preflight_reports_an_unreadable_inventory_instead_of_crashing(fake_adb, monkeypatch, capsys):
    (fake_adb / "not_installed").write_text("", encoding="utf-8")
    monkeypatch.setattr(preflight, "foreign_processes", lambda allow: [])
    monkeypatch.setattr(preflight, "feed_loops", lambda allow: [])
    assert preflight.main([]) == 1
    assert "Bestand nicht lesbar" in capsys.readouterr().out


# --- ui ----------------------------------------------------------------------------------------------------------

UI_XML = ('<hierarchy><node text="Ordner &gt; löschen" content-desc="" bounds="[0,0][126,126]" clickable="true">'
          '<node text="" content-desc="Teilen" bounds="[200,300][347,447]" clickable="true"/></node></hierarchy>')


def test_ui_parse_survives_greater_than_in_text():
    nodes = ui.parse(UI_XML)
    assert nodes[0][0] == "Ordner > löschen" and nodes[0][2] == [0, 0, 126, 126]


def test_ui_clickable_button_takes_its_label_from_a_child():
    xml = ('<hierarchy><node text="" content-desc="" bounds="[0,0][300,147]" clickable="true">'
           '<node text="" content-desc="" bounds="[0,0][10,10]" clickable="false"/>'
           '<node text="Einstellungen" content-desc="" bounds="[50,40][250,100]" clickable="false"/>'
           '</node></hierarchy>')
    assert ui.parse(xml)[0][0] == "Einstellungen"
    assert ui.parse(xml)[1][0] == ""  # nicht klickbare Kinder erben nichts


def test_ui_tap_by_description_and_missing_text(fake_adb, capsys):
    (fake_adb / "ui.xml").write_text(UI_XML, encoding="utf-8")
    assert ui.main(["tap", "Teilen"]) == 0
    assert "shell input tap 273 373" in calls(fake_adb)
    assert ui.main(["tap", "Gibt es nicht"]) == 1


ROW_XML = ('<hierarchy><node text="" content-desc="" bounds="[0,100][1080,200]" clickable="true">'
           '<node text="" content-desc="Löschen" bounds="[920,120][1006,206]" clickable="true"/>'
           '</node></hierarchy>')


def test_ui_row_does_not_take_the_label_of_a_clickable_child(fake_adb):
    """Review PR #34: `tap Löschen` traf die Zeile statt des Knopfs darin."""
    assert ui.parse(ROW_XML)[0][0] == ""
    (fake_adb / "ui.xml").write_text(ROW_XML, encoding="utf-8")
    assert ui.main(["tap", "Löschen"]) == 0
    assert "shell input tap 963 163" in calls(fake_adb)


def test_ui_refuses_a_failed_dump_instead_of_reading_an_old_file(fake_adb, capsys):
    """Review PR #34: bei „could not get idle state“ las ui.py die alte /sdcard/ui.xml."""
    (fake_adb / "ui.xml").write_text(UI_XML, encoding="utf-8")
    (fake_adb / "ui_dump_error").write_text("", encoding="utf-8")
    assert ui.main(["tap", "Teilen"]) == 1
    assert not any(c.startswith("shell input tap") for c in calls(fake_adb))


def test_ui_bounds_reports_touch_targets_in_dp(fake_adb, capsys):
    (fake_adb / "ui.xml").write_text(UI_XML, encoding="utf-8")
    ui.main(["bounds"])
    assert "48x48 dp" in capsys.readouterr().out


# --- drive -------------------------------------------------------------------------------------------------------

def test_drive_route_skips_comments_and_blank_lines(tmp_path):
    route = tmp_path / "r.txt"
    route.write_text("# Daun\n50.19,6.83\n\n50.20,6.84,90\n", encoding="utf-8")
    assert drive.read_route(route) == [(50.19, 6.83), (50.20, 6.84)]


def test_drive_route_without_points_stops(tmp_path):
    route = tmp_path / "r.txt"
    route.write_text("# leer\n", encoding="utf-8")
    with pytest.raises(SystemExit):
        drive.read_route(route)


def test_drive_route_sets_every_point_once(fake_adb, tmp_path):
    route = tmp_path / "r.txt"
    route.write_text("50.1,6.1\n50.2,6.2\n", encoding="utf-8")
    assert drive.main(["route", str(route), "--interval", "0"]) == 0
    sets = [c for c in calls(fake_adb) if "set-test-provider-location" in c]
    assert [s.split("--location ")[1].split()[0] for s in sets] == ["50.1,6.1", "50.2,6.2"]


def test_drive_point_passes_the_accuracy(fake_adb):
    assert drive.main(["point", "50.33", "6.94", "--accuracy", "40"]) == 0
    assert drive.main(["point", "50.33", "6.94"]) == 0
    sets = [c for c in calls(fake_adb) if "set-test-provider-location" in c]
    assert [s.split("--accuracy ")[1].split()[0] for s in sets] == ["40", "8"]


# --- twofinger ---------------------------------------------------------------------------------------------------

def test_twofinger_trail_moves_the_last_finger_down_in_steps():
    assert twofinger.trail_positions(100, 200, 0) == []
    steps = twofinger.trail_positions(100, 200, 50)
    assert len(steps) == 10 and steps[0] == (100, 205) and steps[-1] == (100, 250)


def test_twofinger_message_is_32_bytes_and_fingers_are_symmetric():
    assert len(twofinger.touch(twofinger.DOWN, 10, 1, 2)) == 32
    (x0, y0), (x1, y1) = twofinger.finger_positions(90, 540, 1100, 220)
    assert round(x0 + x1) == 1080 and round(y0 + y1) == 2200


# --- mutate ------------------------------------------------------------------------------------------------------

@pytest.fixture
def mini_repo(tmp_path):
    repo = tmp_path / "repo"
    repo.mkdir()
    (repo / "calc.txt").write_text("limit = 40\nback = 25\n", encoding="utf-8")
    muts = tmp_path / "m.tsv"
    muts.write_text("# name\tdatei\tsuche\tersatz\n"
                    "grenze\tcalc.txt\tlimit = 40\tlimit = 99\n"
                    "rueckweg\tcalc.txt\tback = 25\tback = 26\n", encoding="utf-8")
    return repo, muts


def test_mutate_detects_a_mutation_and_restores_the_file(mini_repo, capsys):
    repo, muts = mini_repo
    code = mutate.main([str(muts), "--repo", str(repo), "--test", "grep -q 'limit = 40' calc.txt",
                        "--only", "grenze"])
    assert code == 0
    assert "grenze: rot" in capsys.readouterr().out
    assert (repo / "calc.txt").read_text(encoding="utf-8") == "limit = 40\nback = 25\n"


def test_mutate_reports_a_surviving_mutation(mini_repo, capsys):
    repo, muts = mini_repo
    code = mutate.main([str(muts), "--repo", str(repo), "--test", "grep -q 'limit = 40' calc.txt"])
    out = capsys.readouterr().out
    assert code == 1 and "rueckweg: ÜBERLEBT" in out and "1/2 rot" in out


def test_mutate_only_runs_the_named_mutation(mini_repo, capsys):
    repo, muts = mini_repo
    mutate.main([str(muts), "--repo", str(repo), "--test", "true", "--only", "rueckweg"])
    out = capsys.readouterr().out
    assert "rueckweg" in out and "grenze" not in out


def test_mutate_missing_search_text_leaves_file_unchanged(mini_repo, tmp_path, capsys):
    repo, _ = mini_repo
    muts = tmp_path / "bad.tsv"
    muts.write_text("weg\tcalc.txt\tgibt es nicht\tx\n", encoding="utf-8")
    assert mutate.main([str(muts), "--repo", str(repo), "--test", "true"]) == 1
    assert "SUCHTEXT FEHLT" in capsys.readouterr().out
    assert (repo / "calc.txt").read_text(encoding="utf-8") == "limit = 40\nback = 25\n"


def test_mutate_stops_when_the_tests_are_red_without_mutation(mini_repo, capsys):
    """Review PR #34: ein immer roter Testbefehl (Tippfehler) zählte jede Mutation als erkannt."""
    repo, muts = mini_repo
    assert mutate.main([str(muts), "--repo", str(repo), "--test", "false"]) == 2
    out = capsys.readouterr().out
    assert "ohne Mutation rot" in out and ": rot" not in out


def test_mutate_restores_the_file_when_terminated(mini_repo):
    """Review PR #34: SIGTERM (Tool-Timeout) ließ die Mutation im Quelltext stehen."""
    repo, muts = mini_repo
    ready = repo / "started"
    cmd = f"if [ -e {ready} ]; then sleep 30; else touch {ready}; fi"
    proc = subprocess.Popen([sys.executable, str(HERE / "mutate.py"), str(muts), "--repo", str(repo),
                             "--test", cmd, "--only", "grenze"])
    for _ in range(100):  # warten, bis die Mutation läuft (Basislauf legt die Marke an)
        if "limit = 99" in (repo / "calc.txt").read_text(encoding="utf-8"):
            break
        time.sleep(0.05)
    proc.terminate()
    proc.wait(timeout=10)
    assert (repo / "calc.txt").read_text(encoding="utf-8") == "limit = 40\nback = 25\n"


def test_mutate_keeps_crlf_line_endings(mini_repo):
    repo, muts = mini_repo
    (repo / "calc.txt").write_bytes(b"limit = 40\r\nback = 25\r\n")
    mutate.main([str(muts), "--repo", str(repo), "--test", "grep -q 'limit = 40' calc.txt", "--only", "grenze"])
    assert (repo / "calc.txt").read_bytes() == b"limit = 40\r\nback = 25\r\n"


def test_mutate_rejects_unknown_only_name(mini_repo):
    repo, muts = mini_repo
    with pytest.raises(SystemExit):
        mutate.main([str(muts), "--repo", str(repo), "--test", "true", "--only", "tippfehler"])


def test_mutate_rejects_a_malformed_line(tmp_path):
    muts = tmp_path / "bad.tsv"
    muts.write_text("nur\tzwei\n", encoding="utf-8")
    with pytest.raises(SystemExit):
        mutate.read_mutations(muts)


# --- startup -----------------------------------------------------------------------------------------------------

START_LOG = """
         1796691540.100  1234  1300 I ActivityTaskManager: START u0 {flg=0x10000000 cmp=de.ctreitges.locuscraft/.MainActivity} with LAUNCH_MULTIPLE from uid 2000 (BAL_ALLOW_PERMISSION) result code=0
         1796691542.850  4321  4321 I MapOverlays: Neu-Lesen: 10 Tracks, 0 Punkte gelesen, 412 ms (Lesen 35 ms)
         1796691549.000  4321  4321 I MapOverlays: Neu-Lesen: 11 Tracks, 99 Punkte gelesen, 80 ms (Lesen 20 ms)
"""


def test_startup_measures_from_app_start_to_the_first_line_message():
    seconds, line = startup.elapsed(START_LOG)
    assert seconds == pytest.approx(2.75)
    assert line == "Neu-Lesen: 10 Tracks, 0 Punkte gelesen, 412 ms (Lesen 35 ms)"


def test_startup_ignores_a_message_before_the_start_and_other_apps():
    old_line = "         1796691530.000  4321  4321 I MapOverlays: Neu-Lesen: 10 Tracks, 0 Punkte gelesen, 5 ms (Lesen 1 ms)\n"
    other = "         1796691539.000  1234  1300 I ActivityTaskManager: START u0 {cmp=com.example.other/.Main} result code=0\n"
    assert startup.elapsed(old_line + other) is None
    seconds, _ = startup.elapsed(old_line + other + START_LOG)
    assert seconds == pytest.approx(2.75)


# --- same --------------------------------------------------------------------------------------------------------

def _photo(path: Path, marks: dict[tuple[int, int], tuple[int, int, int]]) -> Path:
    image_module = pytest.importorskip("PIL.Image")
    image = image_module.new("RGB", (10, 20), (200, 200, 200))
    for xy, color in marks.items():
        image.putpixel(xy, color)
    image.save(path)
    return path


def test_same_ignores_the_status_bar_and_counts_changed_pixels(tmp_path):
    before = _photo(tmp_path / "a.png", {})
    clock = _photo(tmp_path / "b.png", {(3, 1): (0, 0, 0)})  # nur in der Statusleiste anders
    line = _photo(tmp_path / "c.png", {(3, 12): (200, 200, 190), (4, 12): (0, 0, 0)})
    assert same.differing_share(before, clock, top=5) == 0
    assert same.differing_share(before, line, top=5) == pytest.approx(2 / 150)
    assert same.differing_share(before, line, top=5, tolerance=10) == pytest.approx(1 / 150)
    assert same.main([str(before), str(clock), "--top", "5"]) == 0
    assert same.main([str(before), str(line), "--top", "5"]) == 1
    assert same.main([str(before), str(line), "--top", "5", "--max-share", "0.02"]) == 0


def test_same_refuses_photos_of_different_size(tmp_path, capsys):
    image_module = pytest.importorskip("PIL.Image")
    before = _photo(tmp_path / "a.png", {})
    image_module.new("RGB", (10, 21)).save(tmp_path / "b.png")
    assert same.main([str(before), str(tmp_path / "b.png")]) == 1
    assert "Größe verschieden" in capsys.readouterr().err


def test_same_refuses_a_photo_no_taller_than_the_status_bar(tmp_path, capsys):
    before = _photo(tmp_path / "a.png", {})
    after = _photo(tmp_path / "b.png", {(3, 12): (0, 0, 0)})
    assert same.main([str(before), str(after), "--top", "20"]) == 1  # vorher: 0 Bildpunkte verglichen → „gleich“
    assert "nichts unter --top" in capsys.readouterr().err


def test_same_refuses_negative_top_and_tolerance(tmp_path):
    before = _photo(tmp_path / "a.png", {})
    after = _photo(tmp_path / "b.png", {(3, 12): (0, 0, 0)})
    assert same.main([str(before), str(after), "--tolerance", "-1"]) == 1
    assert same.main([str(before), str(after), "--top", "-3"]) == 1


def test_startup_refuses_zero_runs(capsys):
    with pytest.raises(SystemExit) as stop:
        startup.main(["--runs", "0"])
    assert stop.value.code == 2  # argparse-Fehler statt Traceback
    assert "--runs" in capsys.readouterr().err


# --- import_watch ------------------------------------------------------------------------------------------------

def test_import_watch_reads_du_and_reports_peak_against_start():
    assert import_watch.parse_du_kb("2455248\tfiles/oam\n") == 2455248
    assert import_watch.parse_du_kb("") == 0  # Ordner fehlt noch
    assert import_watch.parse_du_kb("du: files/oam: No such file\n") == 0
    line = import_watch.summary("Germany-North.map", 62.6, peak_kb=2_455_248 + 100, start_kb=100, final_bytes=2_514_175_602)
    assert line == "Germany-North.map: 63 s, Spitze 2514 MB (entpackt 2514 MB)"


def test_tools_run_with_isolated_python_from_any_folder(tmp_path):
    out = subprocess.run([sys.executable, "-P", str(HERE / "mutate.py"), "--help"], cwd=tmp_path,
                         capture_output=True, text=True, env={**os.environ, "PYTHONPATH": ""})
    assert out.returncode == 0 and "--only" in out.stdout


# --- frames ------------------------------------------------------------------------------------------------------

def test_frames_parses_batches_and_ignores_other_lines():
    log = ("12-08 03:40:01.100  4711  4800 I TsFrame : Bildzeit ms: 12 15 9\n"
           "12-08 03:40:01.200  4711  4801 I Other   : Bildzeit ms: 99\n"
           "12-08 03:40:02.100  4711  4800 I TsFrame : Bildzeit ms: 30 7\n"
           "12-08 03:40:02.100  4711  4800 I TsFrame : Ebenen ms: 3 1\n")
    assert frames.parse(log) == [12, 15, 9, 30, 7]
    assert frames.parse(log, "Ebenen") == [3, 1]
    assert frames.parse("") == []


def test_frames_summary_median_p95_nearest_rank_and_max():
    assert frames.summary([10] * 19 + [100]) == (10, 10, 100)  # p95 von 20 Werten = 19. Wert
    assert frames.summary(list(range(1, 101))) == (50, 95, 100)  # Median 50,5 → 50 (gerade runden)
    assert frames.summary([7]) == (7, 7, 7)
    with pytest.raises(ValueError):
        frames.summary([])


def test_frames_without_measurement_lines_exits_1(fake_adb, capsys, monkeypatch):
    real_sleep = time.sleep
    monkeypatch.setattr(frames.time, "sleep", lambda s: real_sleep(0.5))  # kurz statt 2 s (/code-review PR #41)
    assert frames.main(["--seconds", "0"]) == 1
    assert "keine Messzeile" in capsys.readouterr().out
    assert calls(fake_adb)[0] == "logcat -T 1 -s TsFrame:I"  # live mitgelesen, nicht danach


# --- follow_check ------------------------------------------------------------------------------------------------

FOLLOW_LOG = (
    "12-08 06:10:01.100  901  901 I TsFollow: Folgen an\n"
    "12-08 06:10:02.100  901  901 I TsFollow: Kamera 50.3300000 6.9400000 zoom 16 welt 33554432 peilung 0.00 folgen true modus COURSE_UP\n"
    "12-08 06:10:03.100  901  901 I TsFrame: Bildzeit ms: 12 15\n"
    "12-08 06:10:04.100  901  901 I TsFollow: Kamera 50.3301349 6.9403660 zoom 16 welt 33554432 peilung 59.98 folgen false modus FREE\n"
)


def camera(lat, lon, bearing=60.0, following=True, world=33554432):
    return follow_check.Camera(lat, lon, world, bearing, following, "COURSE_UP")


def test_follow_check_parses_camera_lines_only():
    first, second = follow_check.parse(FOLLOW_LOG)
    assert first == follow_check.Camera(50.33, 6.94, 33554432, 0.0, True, "COURSE_UP")
    assert (second.bearing, second.following, second.mode) == (59.98, False, "FREE")
    assert follow_check.parse("") == []


def test_follow_check_distance_is_in_screen_pixels():
    # Welt 33 554 432 px breit: 1 px = 360° / Welt in der Länge.
    c = camera(50.33, 6.94)
    assert follow_check.distance_px(c, 50.33, 6.94) == 0
    assert follow_check.distance_px(c, 50.33, 6.94 + 10 * 360 / 33554432) == pytest.approx(10, abs=1e-3)
    # 30 m nach Norden bei 50,33° N: 30 m / (40 075 km · cos 50,33° / Welt) ≈ 39,4 px
    north = follow_check.destination(50.33, 6.94, 0, 30)
    assert follow_check.distance_px(c, *north) == pytest.approx(39.4, abs=0.2)


def test_follow_check_straight_route_keeps_course_and_step():
    points = follow_check.straight(50.33, 6.94, 60, 30, 5)
    assert len(points) == 5 and points[0] == (50.33, 6.94)
    for a, b in zip(points, points[1:]):
        assert follow_check.bearing(a, b) == pytest.approx(60, abs=0.2)
    assert follow_check.bearing((50.0, 7.0), (50.0, 7.001)) == pytest.approx(90, abs=0.01)
    assert follow_check.bearing((50.0, 7.0), (49.999, 7.0)) == pytest.approx(180)


def test_follow_check_run_up_lies_one_step_before_the_start_on_the_same_line():
    before = follow_check.run_up(50.33, 6.94, 60, 30)
    assert follow_check.bearing(before, (50.33, 6.94)) == pytest.approx(60, abs=0.2)
    assert before != (50.33, 6.94)
    c = follow_check.Camera(50.33, 6.94, 46137344, 0.0, True, "COURSE_UP")
    assert follow_check.distance_px(c, *before) == pytest.approx(54.2, abs=0.5)  # 30 m in Zoomstufe 16, Mapsforge-Welt


def test_follow_check_requests_the_measurement_lines(fake_adb):
    """/code-review PR #42: die App schreibt die Messzeilen nur noch auf Anforderung (Log-Stufe des Tags)."""
    follow_check.enable_log()
    assert any(c.endswith("shell setprop log.tag.TsFollow VERBOSE") for c in calls(fake_adb))


def test_follow_check_angle_diff_crosses_north():
    assert follow_check.angle_diff(359.0, 1.5) == pytest.approx(2.5)
    assert follow_check.angle_diff(10.0, 350.0) == pytest.approx(20.0)
    assert follow_check.angle_diff(60.0, 60.0) == 0


def test_follow_check_evaluate_takes_the_worst_values():
    points = follow_check.straight(50.33, 6.94, 60, 30, 6)
    px = 360 / 33554432
    cameras = [
        camera(*points[0], bearing=300.0),  # Tiefpass schwingt noch ein: Drehung zählt erst an den letzten drei
        camera(points[1][0], points[1][1] + 3 * px, bearing=10.0),
        camera(*points[2], bearing=35.0),
        camera(*points[3], bearing=61.0),
        camera(*points[4], bearing=58.0),
        camera(*points[5], bearing=59.5),
    ]
    follow, turn = follow_check.evaluate(points, cameras)
    assert follow == pytest.approx(3, abs=1e-3)
    assert turn == pytest.approx(2.0, abs=0.2)
    cameras[3] = camera(*points[3], bearing=35.0)  # drittletzte Position zählt schon
    assert follow_check.evaluate(points, cameras)[1] == pytest.approx(25.0, abs=0.2)


def test_follow_check_evaluate_refuses_missing_lines_and_a_map_that_does_not_follow():
    points = follow_check.straight(50.33, 6.94, 60, 30, 5)
    full = [camera(*p) for p in points]
    with pytest.raises(ValueError, match="keine Messzeile nach Position 2"):
        follow_check.evaluate(points, [full[0], None, *full[2:]])
    with pytest.raises(ValueError, match="folgt nicht"):
        follow_check.evaluate(points, [full[0], camera(*points[1], following=False), *full[2:]])
    with pytest.raises(ValueError, match="mindestens 5 Positionen"):
        follow_check.evaluate(points[:4], full[:4])


def test_follow_check_gesture_needs_following_off_and_a_map_that_stays():
    point = (50.3310, 6.9420)
    away = camera(50.3300, 6.9400, following=False)
    assert follow_check.gesture_ends_following(away, point)
    assert not follow_check.gesture_ends_following(camera(50.3300, 6.9400, following=True), point)
    assert not follow_check.gesture_ends_following(camera(*point, following=False), point)  # Karte kam trotzdem nach
    assert not follow_check.gesture_ends_following(None, point)


def test_follow_check_verdict_line_and_limits():
    line, ok = follow_check.verdict(0.4, 0.26, True)
    assert line == "L2 Folgen: Abweichung 1 px (≤ 8), Drehen: Abweichung 0.3° (≤ 3), Geste beendet Folgen: ja"
    assert ok
    assert follow_check.verdict(8.0, 3.0, True)[1]
    assert not follow_check.verdict(8.2, 1.0, True)[1]  # 8,2 px zählt als 9
    assert not follow_check.verdict(1.0, 3.2, True)[1]
    line, ok = follow_check.verdict(1.0, 1.0, False)
    assert line.endswith("Geste beendet Folgen: nein") and not ok



# --- engines (E3) -----------------------------------------------------------------------------------------------

import engines  # noqa: E402
import image_check  # noqa: E402


def test_engines_parses_tile_lines_per_zoom():
    log = ("12-08 14:20:01.100 901 950 I TsBench : Karte: Germany-Mid.map, Stil Elevate.xml, Kachel 640 px\n"
           "12-08 14:20:05.100 901 950 I TsBench : Kachel z12: n=25, Median 210 ms, p95 480 ms, alle 1 2\n"
           "12-08 14:20:09.100 901 950 I TsBench : Kachel z14: n=25, Median 95 ms, p95 160 ms, alle 3\n"
           "12-08 14:20:09.200 901 950 I TsBench : Kachel fertig\n")
    assert engines.parse_tiles(log) == {12: (25, 210, 480), 14: (25, 95, 160)}
    assert engines.parse_tiles("") == {}


MEMINFO = """Applications Memory Usage (in Kilobytes):
 App Summary
                       Pss(KB)                        Rss(KB)
                        ------                         ------
           Java Heap:    24812                          35000
         Native Heap:    61440                          62000
 Objects
               Views:       112         ViewRootImpl:        1
         AppContexts:         6           Activities:        1
"""


def test_engines_parses_meminfo_and_counts_map_handles():
    assert engines.parse_meminfo(MEMINFO) == {"java_kb": 24812, "native_kb": 61440, "activities": 1}
    assert engines.parse_meminfo("nichts") == {}
    fds = ("lr-x------ 1 u0_a1 u0_a1 64 2026-12-08 14:00 61 -> /data/media/0/Android/data/x/files/oam/Germany-Mid.map\n"
           "lr-x------ 1 u0_a1 u0_a1 64 2026-12-08 14:00 62 -> /data/app/base.apk\n"
           "lr-x------ 1 u0_a1 u0_a1 64 2026-12-08 14:00 63 -> /data/media/0/Android/data/x/files/oam/Germany-North.map\n")
    assert engines.map_handles(fds) == 2
    assert engines.map_handles("") == 0


def test_engines_switch_needs_two_switches(capsys):
    with pytest.raises(SystemExit):
        engines.main(["switch", "--count", "1"])


# --- image_check (E2) -------------------------------------------------------------------------------------------

def _map_images(tmp_path, map_shift, line_shift, house_share=0.2, scale=1.0):
    """Zwei Track-Bilder mit denselben „Gebäuden“ (Blöcke, Farbe je Stil wie MapLibre bzw. Elevate): im OAM-Bild um
    map_shift verschoben und um scale (um die Bildmitte) gestreckt, Linie/Startmarke um line_shift. Liefert Pfade und
    das Log mit den Referenzzeilen."""
    import numpy as np
    from PIL import Image, ImageDraw
    rng = np.random.default_rng(7)
    houses = (rng.random((90, 120)) < house_share).repeat(9, axis=0).repeat(9, axis=1)  # 810 × 1080
    styles = {"PMTILES": ((226, 223, 218), (215, 214, 211)), "MAPSFORGE": ((239, 243, 239), (231, 223, 222))}
    paths, log = [], []
    for kind, ms, ls in (("PMTILES", (0, 0), (0, 0)), ("MAPSFORGE", map_shift, line_shift)):
        background, house = styles[kind]
        mask = np.roll(np.roll(houses, ms[1], axis=0), ms[0], axis=1)
        if kind == "MAPSFORGE" and scale != 1.0:
            yy, xx = np.indices(mask.shape)
            sy = ((yy - 405) / scale + 405).round().astype(int).clip(0, 809)
            sx = ((xx - 540) / scale + 540).round().astype(int).clip(0, 1079)
            mask = mask[sy, sx]
        img = np.zeros((170 + 810 + 306, 1080, 3), dtype="uint8")
        img[170:980] = np.where(mask[..., None], np.array(house, dtype="uint8"), np.array(background, dtype="uint8"))
        pil = Image.fromarray(img)
        d = ImageDraw.Draw(pil)
        points = {"start": (300, 300), "mitte": (540, 420), "ziel": (800, 560)}
        for name, (x, y) in points.items():
            px, py = x + ms[0] + ls[0], y + ms[1] + ls[1]
            color = image_check.START_GREEN if name == "start" else image_check.LINE_RED
            d.ellipse((px - 12, 170 + py - 12, px + 12, 170 + py + 12), fill=color)
            log.append(f"D TsImage: Referenz {kind} {name} 50.3,6.9 -> {px}.0,{170 + py}.0")  # ganzes Bild
        path = tmp_path / f"{kind}.png"
        pil.save(path)
        paths.append(str(path))
    return paths[1], paths[0], "\n".join(log)


def test_image_check_line_on_the_same_map_spot_passes(tmp_path, capsys):
    oam, ml, log = _map_images(tmp_path, map_shift=(5, -3), line_shift=(0, 0))
    assert image_check.check(oam, ml, log, 2.0) == 0
    out = capsys.readouterr().out
    assert "Karte OAM gegen MapLibre verschoben +5.0,-3.0" in out
    assert "ok: 1080 x 1286 PNG, Linie ± 0.0 px an 3 Referenzpunkten" in out


def test_image_check_line_off_the_map_fails(tmp_path, capsys):
    oam, ml, log = _map_images(tmp_path, map_shift=(0, 0), line_shift=(4, 0))
    assert image_check.check(oam, ml, log, 2.0) == 1
    assert "FEHLER: 1080 x 1286 PNG, Linie ± 4.0 px" in capsys.readouterr().out


def test_image_check_without_reference_lines_fails(tmp_path, capsys):
    oam, ml, _ = _map_images(tmp_path, (0, 0), (0, 0))
    assert image_check.check(oam, ml, "", 2.0) == 1
    assert "Messzeilen fehlen" in capsys.readouterr().out


# --- heap_path (Activity-Leck, Teil 5) ----------------------------------------------------------------------------

import heap_path  # noqa: E402


def _hprof(path, destroyed_flags, weak_holder=False):
    """Kleiner Android-Heap-Dump (Ids 4 Byte): Klasse Holder mit statischem Feld „cache“ → Array → Activities
    (Feld mDestroyed); Holder ist Systemklasse (Wurzel). weak_holder: das Array hängt stattdessen an
    java.lang.ref.Reference.referent (zählt nicht)."""
    import struct
    out = bytearray(b"JAVA PROFILE 1.0.3\0" + struct.pack(">IQ", 4, 0))

    def record(tag, body):
        out.extend(struct.pack(">BII", tag, 0, len(body)) + body)

    names = {1: "Holder", 2: "de/ctreitges/locuscraft/MainActivity", 3: "cache", 4: "mDestroyed", 5: "java/lang/ref/Reference",
             6: "referent"}
    for sid, text in names.items():
        record(0x01, struct.pack(">I", sid) + text.encode())
    for serial, (cid, sid) in enumerate(((100, 1), (200, 2), (300, 5)), 1):
        record(0x02, struct.pack(">IIII", serial, cid, 0, sid))
    heap = bytearray()

    def class_dump(cid, statics, fields, super_id=0):
        body = struct.pack(">II", cid, 0) + struct.pack(">I", super_id) + b"\0" * 20 + struct.pack(">I", 0) + struct.pack(">H", 0)
        body += struct.pack(">H", len(statics)) + b"".join(struct.pack(">IBI", n, 2, v) for n, v in statics)
        body += struct.pack(">H", len(fields)) + b"".join(struct.pack(">IB", n, t) for n, t in fields)
        heap.extend(b"\x20" + body)

    acts = [1000 + i for i in range(len(destroyed_flags))]
    if weak_holder:
        class_dump(100, [(3, 500)], [])
        class_dump(300, [], [(6, 2)])
        heap.extend(b"\x21" + struct.pack(">IIII", 500, 0, 300, 4) + struct.pack(">I", 600))  # Reference.referent → Array
    else:
        class_dump(100, [(3, 600)], [])
    class_dump(200, [], [(4, 4)])  # MainActivity: boolean mDestroyed
    heap.extend(b"\x22" + struct.pack(">IIII", 600, 0, len(acts), 0) + b"".join(struct.pack(">I", a) for a in acts))
    for a, flag in zip(acts, destroyed_flags):
        heap.extend(b"\x21" + struct.pack(">IIII", a, 0, 200, 1) + bytes([flag]))
    heap.extend(b"\x05" + struct.pack(">I", 100))  # ROOT_STICKY_CLASS Holder
    heap.extend(b"\xfe" + struct.pack(">II", 1, 0))  # HEAP_DUMP_INFO (Android)
    record(0x1C, bytes(heap))
    path.write_bytes(bytes(out))
    return str(path)


def test_heap_path_finds_who_holds_a_destroyed_activity(tmp_path, capsys):
    dump = _hprof(tmp_path / "leak.hprof", [1, 0])  # eine beendete, eine laufende Activity
    assert heap_path.main([dump]) == 1
    out = capsys.readouterr().out
    assert "1 beendete de.ctreitges.locuscraft.MainActivity festgehalten" in out
    assert "Wurzel (System-Klasse): Klasse Holder" in out
    assert "Klasse Holder .static cache → Array[2]" in out
    assert "Array[2] .[0] → de.ctreitges.locuscraft.MainActivity" in out


def test_heap_path_ignores_running_activities_and_weak_references(tmp_path, capsys):
    assert heap_path.main([_hprof(tmp_path / "ok.hprof", [0])]) == 0
    assert heap_path.main([_hprof(tmp_path / "weak.hprof", [1], weak_holder=True)]) == 0
    assert "0 beendete" in capsys.readouterr().out


# --- Befunde /code-review PR #43 ------------------------------------------------------------------------------------

def test_image_check_without_buildings_cannot_claim_ok(tmp_path, capsys):
    """Ohne Gebäude lässt sich der Kartenversatz nicht messen: kein „ok“, sondern Fehler."""
    oam, ml, log = _map_images(tmp_path, map_shift=(5, 0), line_shift=(0, 0), house_share=0.0)
    assert image_check.check(oam, ml, log, 2.0) == 1
    assert "Karte nicht vergleichbar" in capsys.readouterr().out


def test_heap_path_takes_the_dump_from_the_configured_device_once_complete(tmp_path, fake_adb, monkeypatch):
    monkeypatch.setattr(heap_path.time, "sleep", lambda s: None)
    (fake_adb / "dump_sizes").write_text("100 5000 9000 9000")  # wächst noch, dann fertig
    (fake_adb / "heap.hprof").write_bytes(b"HPROF")
    out = tmp_path / "x.hprof"
    heap_path.take(str(out))
    assert out.read_bytes() == b"HPROF"
    log = calls(fake_adb)
    assert log.count("shell stat -c %s /data/local/tmp/ts-heap.hprof") == 4
    assert log[-1] == f"pull /data/local/tmp/ts-heap.hprof {out}"


def test_heap_path_does_not_start_from_unreachable_objects(tmp_path, capsys):
    """HPROF 0x90 (ROOT_UNREACHABLE) markiert Müll, keine Wurzel."""
    dump = _hprof(tmp_path / "u.hprof", [1])
    data = bytearray(open(dump, "rb").read())
    # Systemklassen-Wurzel (0x05 + Holder-Id 100) durch „unerreichbar“ (0x90) ersetzen
    i = data.rfind(bytes([0x05, 0, 0, 0, 100]))
    data[i] = 0x90
    (tmp_path / "u.hprof").write_bytes(bytes(data))
    assert heap_path.main([str(tmp_path / "u.hprof")]) == 0
    assert "0 beendete" in capsys.readouterr().out


def test_engines_switch_needs_a_second_visit_to_the_same_map(fake_adb):
    with pytest.raises(SystemExit) as e:
        engines.main(["switch", "--count", "2", "--maps", "eifel", "OpenAndroMaps"])
    assert e.value.code == 2  # argparse-Fehler, kein Wechsel
    assert not (fake_adb / "calls.log").exists()


def test_engines_memory_says_when_the_app_is_not_running(fake_adb, capsys):
    (fake_adb / "not_running").write_text("")
    with pytest.raises(SystemExit) as e:
        engines.main(["memory"])
    assert "läuft nicht" in str(e.value.code)


def test_engines_counts_oam_parts_for_the_handle_check(fake_adb):
    (fake_adb / "oam_ls").write_bytes(b"Germany-Mid.map\nGermany-North.map\nGermany-South.map\nx.part\n")
    assert engines.oam_parts() == 3


def test_engines_tiles_stops_on_a_bench_error(fake_adb, capsys, monkeypatch):
    monkeypatch.setattr(engines.time, "sleep", lambda s: None)
    (fake_adb / "logcat.txt").write_text("12-08 15:00:00.000 9 9 E TsBench : Kachel Fehler: keine OpenAndroMaps-Teile\n")
    assert engines.main(["tiles", "--timeout", "5"]) == 1
    assert "Kachel Fehler: keine OpenAndroMaps-Teile" in capsys.readouterr().out
    assert sum(1 for c in calls(fake_adb) if c.startswith("logcat -d")) == 1  # sofort aufgehört, nicht bis zum Zeitlimit


# --- Kleinigkeiten Teil 5 (Kompass 01a2564b, Punkte 4/5) ----------------------------------------------------------

def test_image_check_flags_a_scale_difference_between_the_maps(tmp_path, capsys):
    """Gestreckte OAM-Karte (1 %): Gesamtversatz 0, die Viertel verschieben sich aber gegeneinander — kein „ok“."""
    oam, ml, log = _map_images(tmp_path, map_shift=(0, 0), line_shift=(0, 0), scale=1.01)
    assert image_check.check(oam, ml, log, 2.0) == 1
    out = capsys.readouterr().out
    assert "Maßstab" in out
    assert "Viertel ± 2." in out and "(4/4 bewertet" in out


def test_image_check_accepts_quarters_that_move_with_the_map(tmp_path, capsys):
    oam, ml, log = _map_images(tmp_path, map_shift=(5, -3), line_shift=(0, 0))
    assert image_check.check(oam, ml, log, 2.0) == 0
    assert "Maßstab" not in capsys.readouterr().out


def test_engines_oam_parts_without_the_folder_counts_none(fake_adb):
    (fake_adb / "oam_missing").write_text("")
    assert engines.oam_parts() == 0


def test_engines_oam_parts_without_the_app_stops_with_a_message(fake_adb):
    (fake_adb / "not_installed").write_text("")
    with pytest.raises(SystemExit) as e:
        engines.oam_parts()
    assert "run-as: unknown package" in str(e.value.code)


def test_heap_path_waits_while_the_dump_file_does_not_exist_yet(tmp_path, fake_adb, monkeypatch):
    monkeypatch.setattr(heap_path.time, "sleep", lambda s: None)
    (fake_adb / "dump_sizes").write_text("missing missing 9000 9000")
    (fake_adb / "heap.hprof").write_bytes(b"HPROF")
    out = tmp_path / "x.hprof"
    heap_path.take(str(out))
    assert out.read_bytes() == b"HPROF"


def test_heap_path_without_a_dump_file_stops_with_a_message(tmp_path, fake_adb, monkeypatch):
    monkeypatch.setattr(heap_path.time, "sleep", lambda s: None)
    (fake_adb / "dump_sizes").write_text("missing")
    with pytest.raises(SystemExit) as e:
        heap_path.take(str(tmp_path / "x.hprof"))
    assert "nicht fertig" in str(e.value.code)


def test_heap_path_stops_with_the_reason_when_stat_fails_otherwise(tmp_path, fake_adb, monkeypatch):
    monkeypatch.setattr(heap_path.time, "sleep", lambda s: None)
    (fake_adb / "dump_sizes").write_text("offline")
    with pytest.raises(SystemExit) as e:
        heap_path.take(str(tmp_path / "x.hprof"))
    assert "device offline" in str(e.value.code)
    assert sum(1 for c in calls(fake_adb) if c.startswith("shell stat")) == 1  # nicht 120 s gewartet
