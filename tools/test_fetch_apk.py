"""Tests für fetch_apk.py mit gefälschtem gh (TS-SEC-05): die APK fürs Handy kommt nur aus einem grünen main-Lauf.

Das falsche gh (TS_GH) beantwortet die Aufrufe aus Dateien in FAKE_GH_DIR und schreibt jeden Aufruf nach calls.log.
"""
import hashlib
import json
import re
import sys
import textwrap
from pathlib import Path

import pytest

HERE = Path(__file__).parent
REPO = HERE.parent
sys.path.insert(0, str(HERE))
import fetch_apk  # noqa: E402
from conftest import RUN_NUMBER, SHA, fake_apk  # noqa: E402

GREEN_MAIN = {"databaseId": 48097145012, "headSha": SHA, "headBranch": "main", "event": "push", "conclusion": "success",
              "number": RUN_NUMBER}
APK = fake_apk()
FAKE_GH = textwrap.dedent('''\
    #!/usr/bin/env python3
    import os, sys
    from pathlib import Path
    d = Path(os.environ["FAKE_GH_DIR"])
    args = sys.argv[1:]
    with open(d / "calls.log", "a", encoding="utf-8") as log:
        log.write(" ".join(args) + "\\n")
    if (d / "fail").exists() and args[:2] == (d / "fail").read_text().split():
        sys.stderr.write("gh: HTTP 502\\n")
        sys.exit(1)
    if args[:2] == ["run", "list"]:
        sys.stdout.write((d / "runs.json").read_text())
    elif args[:1] == ["api"]:
        sys.stdout.write((d / "tip").read_text() + "\\n")
    elif args[:2] == ["run", "download"]:
        target = Path(args[args.index("-D") + 1])
        target.mkdir(parents=True, exist_ok=True)
        if not (d / "empty_artifact").exists():
            (target / (args[args.index("-n") + 1] + ".apk")).write_bytes((d / "apk").read_bytes())
    else:
        sys.exit(2)
''')


@pytest.fixture
def gh(tmp_path, monkeypatch, sdk):
    """Gefälschtes gh mit einem grünen main-Lauf; die Tests ändern einzelne Antworten."""
    d = tmp_path / "gh"
    d.mkdir()
    exe = d / "gh"
    exe.write_text(FAKE_GH, encoding="utf-8")
    exe.chmod(0o755)
    (d / "runs.json").write_text(json.dumps([GREEN_MAIN]), encoding="utf-8")
    (d / "tip").write_text(SHA, encoding="utf-8")
    (d / "apk").write_bytes(APK)
    monkeypatch.setenv("TS_GH", str(exe))
    monkeypatch.setenv("FAKE_GH_DIR", str(d))
    return d


def calls(d: Path) -> list[list[str]]:
    log = d / "calls.log"
    return [line.split() for line in log.read_text(encoding="utf-8").splitlines()] if log.exists() else []


def downloads(d: Path) -> list[list[str]]:
    return [c for c in calls(d) if c[:2] == ["run", "download"]]


def test_loads_exactly_the_newest_green_push_run_on_main(gh, tmp_path, capsys):
    target = tmp_path / "apk"
    assert fetch_apk.main(["--dir", str(target)]) == 0
    listed = next(c for c in calls(gh) if c[:2] == ["run", "list"])
    for flag, value in (("--branch", "main"), ("--event", "push"), ("--status", "success"), ("--workflow", "Build")):
        assert listed[listed.index(flag) + 1] == value
    # Der Abruf nennt die Lauf-Id: ohne sie nähme gh das neueste Artefakt irgendeines Zweigs.
    assert [c[2] for c in downloads(gh)] == ["48097145012"]
    assert (target / "app-release.apk").read_bytes() == APK
    out = capsys.readouterr().out
    assert hashlib.sha256(APK).hexdigest() in out
    assert SHA in out and "48097145012" in out


def test_every_call_goes_to_the_one_source_repo(gh, tmp_path):
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 0
    named = [re.findall(r"CTreitges/[\w.-]+", " ".join(c)) for c in calls(gh)]
    assert named == [["CTreitges/trailscout-app"]] * 3


def test_without_a_green_main_run_nothing_is_loaded(gh, tmp_path, capsys):
    (gh / "runs.json").write_text("[]", encoding="utf-8")
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 1
    assert downloads(gh) == []
    assert "ok" not in capsys.readouterr().out


@pytest.mark.parametrize("wrong", [
    {"headBranch": "fix/container-tools-t5"},  # Artefakt eines PR-Zweigs (Lage am 09.12.2026)
    {"event": "pull_request"},  # PR aus einem Zweig, der auch „main“ heißt (Fork)
    {"conclusion": "failure"},  # roter Lauf
    {"databaseId": None},
    {"number": None},
])
def test_a_run_that_is_not_a_green_push_on_main_is_refused(gh, tmp_path, wrong):
    # Die Filter von gh allein genügen nicht: die Antwort wird selbst noch einmal geprüft.
    (gh / "runs.json").write_text(json.dumps([GREEN_MAIN | wrong]), encoding="utf-8")
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 1
    assert downloads(gh) == []


def test_main_ahead_of_the_green_run_is_said_and_the_checked_state_is_loaded(gh, tmp_path, capsys):
    tip = "4653bc3" + "0" * 33
    (gh / "tip").write_text(tip, encoding="utf-8")
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 0
    assert [c[2] for c in downloads(gh)] == ["48097145012"]
    out = capsys.readouterr().out
    assert "Hinweis" in out and tip[:7] in out


@pytest.mark.parametrize("failing", ["run list", "api repos/CTreitges/trailscout-app/commits/main", "run download"])
def test_a_gh_error_never_ends_as_ok(gh, tmp_path, capsys, failing):
    (gh / "fail").write_text(failing, encoding="utf-8")
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 1
    captured = capsys.readouterr()
    assert "ok" not in captured.out
    assert "HTTP 502" in captured.err


def test_a_download_without_apk_is_not_ok(gh, tmp_path, capsys):
    (gh / "empty_artifact").touch()
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 1
    assert "ok" not in capsys.readouterr().out


def test_a_filled_target_folder_is_not_mixed_with_an_old_apk(gh, tmp_path):
    target = tmp_path / "apk"
    target.mkdir()
    (target / "app-debug.apk").write_bytes(b"alt")
    assert fetch_apk.main(["--dir", str(target)]) == 1
    assert downloads(gh) == []
    assert (target / "app-debug.apk").read_bytes() == b"alt"


def test_missing_gh_is_one_clear_line_not_a_traceback(gh, tmp_path, monkeypatch, capsys):
    # Nicht-interaktive Shell auf einem Server: ~/.local/bin liegt nicht im PATH.
    monkeypatch.setenv("TS_GH", str(tmp_path / "gibt-es-nicht" / "gh"))
    assert fetch_apk.main(["--dir", str(tmp_path / "apk")]) == 1
    captured = capsys.readouterr()
    assert "TS_GH" in captured.err and "ok" not in captured.out


def test_a_target_that_is_a_file_is_a_clear_error(gh, tmp_path, capsys):
    target = tmp_path / "apk"
    target.write_bytes(b"keine Ordner")
    assert fetch_apk.main(["--dir", str(target)]) == 1
    assert downloads(gh) == []
    assert "ok" not in capsys.readouterr().out


@pytest.mark.parametrize("changes, reason", [
    ({"debuggable": True}, "per USB auslesbar"),
    ({"certs": ["a" * 64]}, "Fremde Signatur"),
    ({"code": RUN_NUMBER - 1}, "versionCode"),
    ({"name": "1.0.0-1234567"}, "gehört nicht zu Commit"),
    ({"package": "de.example.other"}, "Paket"),
])
def test_an_apk_that_fails_the_check_never_reaches_the_target_folder(gh, tmp_path, capsys, changes, reason):
    (gh / "apk").write_bytes(fake_apk(**changes))
    target = tmp_path / "apk"
    assert fetch_apk.main(["--dir", str(target)]) == 1
    captured = capsys.readouterr()
    assert reason in captured.err and "ok" not in captured.out
    assert list(tmp_path.rglob("*.apk")) == []


def test_the_debug_build_for_the_container_only_on_request(gh, tmp_path, capsys):
    (gh / "apk").write_bytes(fake_apk(debuggable=True))
    target = tmp_path / "apk"
    assert fetch_apk.main(["--debug", "--dir", str(target)]) == 0
    assert [p.name for p in target.iterdir()] == ["app-debug.apk"]
    assert "nicht aufs Handy" in capsys.readouterr().out


# --- Die Anleitungen ---

def test_script_and_guide_name_one_repo_as_the_source_and_say_why():
    # Der versionCode ist der Laufzähler eines Repos. Eine APK aus einem zweiten Repo mit höherem Zähler sperrte auf dem
    # Handy jedes spätere Update aus dem ersten.
    guide = (REPO / "docs" / "setup.md").read_text(encoding="utf-8")
    section = guide.split("\n## 5. ")[1].split("\n## ")[0]
    for text in ((HERE / "fetch_apk.py").read_text(encoding="utf-8"), section):
        assert set(re.findall(r"CTreitges/[\w-]+", text)) == {"CTreitges/trailscout-app"}
    reason = next(line for line in section.split("\n- ") if "einzige Quelle" in line)
    assert "versionCode" in reason and "höhere Nummer sperrt alle niedrigeren" in " ".join(reason.split())


def test_docs_name_the_script_and_no_download_without_run_id():
    # `gh run download` ohne Lauf-Id holt das neueste Artefakt irgendeines Zweigs; am 09.12.2026 war das die APK aus
    # PR #52. Erlaubt ist der Befehl nur mit Lauf-Id (Ziffern oder <Platzhalter>) oder im Warnsatz „ohne Lauf-Id“.
    # docs/setup.md ist überall Pflicht, CLAUDE.md nur, wo es sie gibt.
    guides = [REPO / "docs" / "setup.md", *(p for p in [REPO / "CLAUDE.md"] if p.exists())]
    docs = sorted({*guides, *(REPO / "docs").rglob("*.md")})
    bare = [f"{p.relative_to(REPO)}:{n}" for p in docs for n, line in enumerate(p.read_text(encoding="utf-8").splitlines(), 1)
            if re.search(r"gh run download(?!\s+(\d|<))", line) and "ohne Lauf-Id" not in line]
    assert bare == []
    for guide in guides:
        assert "tools/fetch_apk.py" in guide.read_text(encoding="utf-8"), guide.name
