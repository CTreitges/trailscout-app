"""Wächter für das öffentliche Repo: prüft, was tools/public_export.py schreibt.

Geprüft wird der letzte Commit, nicht der Arbeitsordner (genau das, was der Export schreibt). Der Test läuft hier und im
öffentlichen Repo; liegt der exportierte Baum noch ohne Git da, prüft er den Ordner selbst.
Allgemeine Muster stehen in GENERAL, weitere in tools/extra_patterns.tsv, wo es diese Datei gibt.
"""
import ipaddress
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import NamedTuple

import pytest

import public_export

REPO = Path(__file__).resolve().parent.parent
PATTERN_FILE = "tools/extra_patterns.tsv"
CACHES = {"__pycache__", ".pytest_cache", ".git"}

# Positivliste. Was hier fehlt, macht den Test rot: erst prüfen, ob es öffentlich sein darf, dann eintragen.
TOP_LEVEL = {".github", ".gitignore", "README.md", "app", "build.gradle.kts", "docs", "gradle", "gradle.properties", "gradlew",
             "gradlew.bat", "settings.gradle.kts", "tools"}
FOLDERS = {"docs/adr", "docs/design", "tools/container", "tools/hiking", "tools/routing", "tools/ts_icons_ref",
           "tools/ts_icons_ref/svg"}
# Bilder und Binärdateien: Ordner (mit allem darin) und Endung.
BINARIES = {("app/libs", ".jar"), ("app/src/main/assets/glyphs", ".pbf"), ("app/src/main/assets/sprites", ".png"),
            ("gradle/wrapper", ".jar"), ("tools/ts_icons_ref", ".png"), ("tools/ts_icons_ref/svg", ".svg")}
IMAGES = {".avif", ".bmp", ".gif", ".heic", ".ico", ".jpeg", ".jpg", ".pdf", ".png", ".svg", ".tif", ".tiff", ".webp"}


class Rule(NamedTuple):
    name: str
    pattern: str
    allowed: str = ""  # Ausdruck für „pfad:zeile“


# So geschrieben, dass kein Ausdruck sich selbst meldet. Beispielnamen (example.org, *.invalid) sind frei.
GENERAL = [
    Rule("E-Mail-Adresse", r"(?<![\w.+-])(?!(?:this|super)@)[\w.+-]+@(?!\d+x\.|(?:[\w-]+\.)*(?:example\.\w+|(?:example|invalid|test)\b))"
                           r"(?:[\w-]+\.)+[a-z]{2,}\b"),
    Rule("Benutzerordner", r"/home/\w[\w.-]*|/Users/\w[\w.-]*|\b[a-z]:[\\/]+Users[\\/]+\w[\w.-]*"),
    Rule("Privater Schlüssel", r"BEGIN [A-Z ]*PRIVATE KEY"),
    Rule("GitHub-Token", r"\bgh[pousr]_[a-z0-9]{20,}|\bgithub_pat_[a-z0-9_]{20,}"),
    Rule("Session-Link", r"claude\.ai/\w|\bsession_[a-z0-9]{20,}"),
    # .gitignore hält diesen Ordner gerade draußen.
    Rule("Werkzeug-Ordner", r"[.]claude(?:/|\.json)", r"\.gitignore:"),
]
IP_NAME = "IP-Adresse"
IP_CANDIDATE = re.compile(r"(?<![\w.])\d{1,3}(?:\.\d{1,3}){3}(?!\.?\w)|(?<![\w:])[0-9a-f]{4}:[0-9a-f:]*:[0-9a-f:]*(?![\w:])", re.I)
EXAMPLE_NETS = [ipaddress.ip_network(n) for n in ("192.0.2.0/24", "198.51.100.0/24", "203.0.113.0/24", "2001:db8::/32")]


def has_ip(line: str) -> bool:
    """Echte Adresse; Schleifen- und Beispieladressen zählen nicht."""
    for candidate in IP_CANDIDATE.findall(line):
        try:
            address = ipaddress.ip_address(candidate)
        except ValueError:
            continue
        if not address.is_loopback and not any(address in net for net in EXAMPLE_NETS):
            return True
    return False


def parse_patterns(text: str) -> tuple[list[tuple[Rule, list[str]]], list[str]]:
    """(Regeln mit ihren Beispielzeilen, Zeilen ohne Treffer) aus der Musterdatei; das Format steht in ihrem Kopf."""
    rules, harmless = [], []
    for number, line in enumerate(text.splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        match line.split("\t"):
            case ["muster", name, pattern, allowed, *examples] if name and pattern and allowed and examples and all(examples):
                rules.append((Rule(name, pattern, "" if allowed == "-" else allowed), examples))
            case ["erlaubt", example]:
                harmless.append(example)
            case _:
                raise ValueError(f"{PATTERN_FILE}:{number}: Zeile passt nicht zum Format im Kopf der Datei")
    return rules, harmless


def paths_in(repo: Path) -> list[str]:
    """Was eingecheckt ist; ohne Git, was im Ordner liegt."""
    if (repo / ".git").exists():
        return [path for _, _, path in public_export.committed_files(repo)]
    return [p.relative_to(repo).as_posix() for p in files_of(repo)]


def excludes(repo: Path = REPO) -> list[str]:
    return public_export.parse_excludes((repo / public_export.EXCLUDE_FILE).read_text(encoding="utf-8"))


def extra_patterns() -> tuple[list[tuple[Rule, list[str]]], list[str]]:
    # Eingecheckt, aber im Ordner gelöscht: read_text scheitert, statt still weniger zu prüfen.
    if PATTERN_FILE not in paths_in(REPO):
        return [], []
    return parse_patterns((REPO / PATTERN_FILE).read_text(encoding="utf-8"))


def all_rules() -> list[Rule]:
    return GENERAL + [rule for rule, _ in extra_patterns()[0]]


def exclusion_problems(repo: Path, public: bool) -> list[str]:
    """Das Ausgangs-Repo hat jeden Pfad der Ausschlussliste, das öffentliche keinen. Alles dazwischen ist ein Fehler:
    dort wurde etwas eingecheckt, oder hier fehlt etwas, zum Beispiel die Musterdatei."""
    listed, paths = excludes(repo), paths_in(repo)
    present = [e for e in listed if any(public_export.is_excluded(p, [e]) for p in paths)]
    if not present or (len(present) == len(listed) and not public):
        return []
    if public:
        return [f"darf nicht im öffentlichen Repo liegen: {e}" for e in present]
    return [f"eingecheckt: {e}" for e in present] + [f"fehlt: {e}" for e in listed if e not in present]


def files_of(root: Path) -> list[Path]:
    return sorted(p for p in root.rglob("*") if p.is_file() and not CACHES & set(p.relative_to(root).parts))


def is_known_binary(rel: str) -> bool:
    return any(rel.startswith(folder + "/") and rel.endswith(suffix) for folder, suffix in BINARIES)


def is_image_or_binary(path: Path) -> bool:
    if path.suffix.lower() in IMAGES:
        return True
    data = path.read_bytes()
    try:
        data.decode("utf-8")
    except UnicodeDecodeError:
        return True
    return b"\0" in data


def unlisted(root: Path) -> list[str]:
    """Neues, das noch niemand für das öffentliche Repo freigegeben hat."""
    found = set()
    for path in files_of(root):
        rel = path.relative_to(root)
        if rel.parts[0] not in TOP_LEVEL:
            found.add(f"neu auf oberster Ebene: {rel.parts[0]}")
        if rel.parts[0] in ("docs", "tools"):
            found |= {f"neuer Ordner: {p}" for p in map(Path.as_posix, rel.parents) if "/" in p and p not in FOLDERS}
        if not is_known_binary(rel.as_posix()) and is_image_or_binary(path):
            found.add(f"neues Bild oder neue Binärdatei: {rel.as_posix()}")
    return sorted(found)


def lines_of(path: Path, root: Path) -> list[str]:
    """Zeilen einer Datei; leer nur bei bekannten Binärdateien. Unbekannte meldet unlisted()."""
    rel = path.relative_to(root).as_posix()
    if is_known_binary(rel) and path.suffix != ".svg":
        return []
    return path.read_bytes().decode("utf-8", errors="replace").splitlines()


def findings(root: Path, rules: list[Rule]) -> list[str]:
    found = []
    for path in files_of(root):
        rel = path.relative_to(root).as_posix()
        # Zeile 0 = der Pfad selbst.
        for number, line in enumerate([rel, *lines_of(path, root)]):
            names = [r.name for r in rules if re.search(r.pattern, line, flags=re.I)
                     and not (r.allowed and re.match(r.allowed, f"{rel}:{line}"))]
            found += [f"{rel}:{number}: {name}" for name in names + [IP_NAME] * has_ip(line)]
    return found


@pytest.fixture(scope="module")
def tree():
    if not (REPO / ".git").exists():
        yield REPO
        return
    with tempfile.TemporaryDirectory() as folder:
        public_export.export(REPO, Path(folder))
        yield Path(folder)


# --- Der echte Baum ---

def test_the_exported_tree_follows_every_pattern(tree):
    assert findings(tree, all_rules()) == []


def test_everything_in_the_exported_tree_is_on_the_allow_list(tree):
    assert unlisted(tree) == []


def test_this_repo_holds_all_excluded_paths_or_none():
    # Vor dem Export geprüft: der filtert sie heraus. In der CI sagt GitHub selbst, ob das Repo öffentlich ist.
    assert exclusion_problems(REPO, public=os.environ.get("TS_REPO_PRIVATE") == "false") == []


def test_the_exported_tree_has_no_excluded_path_but_the_whole_app(tree):
    assert [e for e in excludes() if (tree / e).exists()] == []
    for rel in ("README.md", "app/build.gradle.kts", "gradlew", "app/src/main/res/values/strings.xml",
                ".github/workflows/build.yml", "docs/setup.md", "tools/test_public_export.py"):
        assert (tree / rel).is_file(), rel
    assert os.access(tree / "gradlew", os.X_OK)


@pytest.mark.parametrize("path", ["research/screens/x.png", ".mcp.json", "CLAUDE.md", "docs/feature-inventory.md",
                                  "docs/roadmap.md", "docs/reviews/roadmap-review.md", "tools/check_docs.py", "tools/test_check_docs.py",
                                  PATTERN_FILE])
def test_the_list_excludes_every_internal_path(path):
    assert public_export.is_excluded(path, excludes())


def test_no_document_or_comment_points_to_an_excluded_file(tree):
    # Die Werkzeuge und .gitignore dürfen die Pfade nennen: sie arbeiten damit.
    names = re.compile("|".join(re.escape(e.rstrip("/")) + r"\b" for e in excludes()))
    files = [p for p in files_of(tree) if p.relative_to(tree).parts[0] not in ("tools", ".gitignore")]
    assert [f"{p.relative_to(tree)}:{n}" for p in files for n, line in enumerate(lines_of(p, tree), 1)
            if names.search(line)] == []


# --- Der Wächter selbst ---

# Mit + getrennt, damit die Beispiele nicht selbst gemeldet werden.
@pytest.mark.parametrize("line, what", [
    ("Fragen an jemand@" + "firma.de", "E-Mail-Adresse"),
    ("<vor.nach+x@" + "mail.firma.com>", "E-Mail-Adresse"),
    ("-v /home/" + "jemand/x:/data", "Benutzerordner"),
    ("unter C:\\" + "Users\\Jemand\\x", "Benutzerordner"),
    ("unter C:/" + "Users/Jemand/x", "Benutzerordner"),
    ("in /Users/" + "jemand", "Benutzerordner"),
    ("-----BEGIN " + "PRIVATE KEY-----", "Privater Schlüssel"),
    ("-----BEGIN OPENSSH " + "PRIVATE KEY-----", "Privater Schlüssel"),
    ("token: ghp_" + "a1B2" * 9, "GitHub-Token"),
    ("token: github_pat_" + "a1B2_" * 9, "GitHub-Token"),
    ("siehe https://claude.ai" + "/code/x", "Session-Link"),
    ("siehe session_" + "01Ab" * 6, "Session-Link"),
    ("Plan in ." + "claude/goals/x.md", "Werkzeug-Ordner"),
    ("Server 8.8" + ".8.8", IP_NAME),
    ("http://192.168" + ".178.20:8080/", IP_NAME),
    ("Server 2a01" + ":4f8:1:2::1", IP_NAME),
])
def test_each_general_pattern_reports_its_line(tmp_path, line, what):
    (tmp_path / "a.md").write_text(f"ok\n{line}\n", encoding="utf-8")
    assert findings(tmp_path, GENERAL) == [f"a.md:2: {what}"]


def test_each_extra_pattern_reports_its_lines(tmp_path):
    # Ohne Musterdatei (öffentliches Repo) gibt es hier nichts zu prüfen.
    rules, harmless = extra_patterns()
    missed = []
    for rule, examples in rules:
        for example in examples:
            (tmp_path / "a.md").write_text(f"ok\n{example}\n", encoding="utf-8")
            if findings(tmp_path, [rule]) != [f"a.md:2: {rule.name}"]:
                missed.append(f"{rule.name}: {example}")
    assert missed == []
    (tmp_path / "a.md").write_text("\n".join(harmless), encoding="utf-8")
    assert findings(tmp_path, all_rules()) == []


def test_harmless_lines_and_known_binaries_are_not_reported(tmp_path):
    glyphs = tmp_path / "app/src/main/assets/glyphs/A/0-255.pbf"
    glyphs.parent.mkdir(parents=True)
    glyphs.write_bytes(b"\xff\x00 8.8" + b".8.8")
    (tmp_path / "README.md").write_text(
        "t@example.org t@example.invalid light@2x.png actions/checkout@3d3c42e5aac5 this@Screen.finish 127.0.0.1:5555 ::1\n"
        "192.0.2.7 2001:db8::1 Fassung 1.2.3 um 12:34:56 /home/<nutzer> foo::bar\n", encoding="utf-8")
    assert findings(tmp_path, GENERAL) == [] and unlisted(tmp_path) == []


def test_an_exception_applies_only_to_its_path_and_line(tmp_path):
    for name in ("a.xml", "b.xml"):
        (tmp_path / name).write_text('<s name="ok">Wort</s>\n<s name="x">Wort</s>\n', encoding="utf-8")
    assert findings(tmp_path, [Rule("Wort", "wort", r'a\.xml:<s name="ok">')]) == ["a.xml:2: Wort", "b.xml:1: Wort", "b.xml:2: Wort"]


@pytest.mark.parametrize("line", ["muster\tName\tx\t-", "muster\tName\tx\t-\t", "muster\tName x - Beispiel", "sonstwas"])
def test_a_broken_line_in_the_pattern_file_is_an_error(line):
    with pytest.raises(ValueError, match=f"{PATTERN_FILE}:2: "):
        parse_patterns(f"# Kopf\n{line}\n")


@pytest.mark.parametrize("rel, content, message", [
    ("notizen/plan.md", b"x", "neu auf oberster Ebene: notizen"),
    ("plan.md", b"x", "neu auf oberster Ebene: plan.md"),
    ("docs/notizen/plan.md", b"x", "neuer Ordner: docs/notizen"),
    ("tools/container/neu/x.py", b"x", "neuer Ordner: tools/container/neu"),
    ("docs/design/handy.png", b"x", "neues Bild oder neue Binärdatei: docs/design/handy.png"),
    ("app/src/main/res/drawable/foto.WEBP", b"x", "neues Bild oder neue Binärdatei: app/src/main/res/drawable/foto.WEBP"),
    ("app/src/main/assets/glyphs/foto.jpg", b"x", "neues Bild oder neue Binärdatei: app/src/main/assets/glyphs/foto.jpg"),
    ("app/daten.bin", b"\xff\xfe", "neues Bild oder neue Binärdatei: app/daten.bin"),
    ("app/daten.txt", b"a\0b", "neues Bild oder neue Binärdatei: app/daten.txt"),
])
def test_anything_new_is_reported_until_it_is_listed(tmp_path, rel, content, message):
    (tmp_path / rel).parent.mkdir(parents=True, exist_ok=True)
    (tmp_path / rel).write_bytes(content)
    assert unlisted(tmp_path) == [message]


# --- Das Werkzeug ---

def git(repo: Path, *args: str) -> str:
    return subprocess.run(["git", "-C", str(repo), "-c", "user.name=t", "-c", "user.email=t@example.invalid", *args],
                          check=True, capture_output=True, text=True).stdout


def snapshot(root: Path) -> dict[str, tuple[bytes, bool]]:
    """Inhalt und Ausführbarkeit jeder Datei."""
    return {p.relative_to(root).as_posix(): (p.read_bytes(), os.access(p, os.X_OK)) for p in files_of(root)}


@pytest.fixture
def small_repo(tmp_path, monkeypatch):
    # Git-Einstellungen und Hooks des Rechners bleiben draußen.
    monkeypatch.setenv("GIT_CONFIG_GLOBAL", os.devnull)
    monkeypatch.setenv("GIT_CONFIG_SYSTEM", os.devnull)
    repo = tmp_path / "repo"
    for rel, text in {"tools/public_exclude.txt": "# Hinweis\n\nCLAUDE.md\nresearch\n", "CLAUDE.md": "intern",
                      "research/a/b.png": "bild", "research.md": "bleibt", "docs/CLAUDE.md": "bleibt",
                      "über uns.txt": "Grüße\r\n", "run.sh": "#!/bin/sh\n"}.items():
        (repo / rel).parent.mkdir(parents=True, exist_ok=True)
        (repo / rel).write_bytes(text.encode())
    (repo / "run.sh").chmod(0o755)
    git(repo, "init", "-q")
    git(repo, "add", "-A")
    git(repo, "commit", "-qm", "x")
    return repo


def remove(repo: Path, *paths: str) -> None:
    git(repo, "rm", "-rq", *paths)
    git(repo, "commit", "-qm", "weg")


def test_a_missing_internal_file_is_an_error_here(small_repo):
    assert exclusion_problems(small_repo, public=False) == []
    remove(small_repo, "CLAUDE.md")
    assert exclusion_problems(small_repo, public=False) == ["eingecheckt: research", "fehlt: CLAUDE.md"]


def test_an_excluded_path_committed_in_the_public_repo_is_an_error(small_repo):
    # Vollständig hochgeladen: das erkennt nur die Angabe von GitHub.
    assert exclusion_problems(small_repo, public=True) == [
        "darf nicht im öffentlichen Repo liegen: CLAUDE.md", "darf nicht im öffentlichen Repo liegen: research"]
    remove(small_repo, "research")
    assert exclusion_problems(small_repo, public=True) == ["darf nicht im öffentlichen Repo liegen: CLAUDE.md"]
    assert exclusion_problems(small_repo, public=False) == ["eingecheckt: CLAUDE.md", "fehlt: research"]
    remove(small_repo, "CLAUDE.md")
    assert exclusion_problems(small_repo, public=True) == exclusion_problems(small_repo, public=False) == []


def test_a_committed_pattern_file_that_is_gone_from_the_folder_is_an_error(small_repo, monkeypatch):
    monkeypatch.setattr(sys.modules[__name__], "REPO", small_repo)
    assert extra_patterns() == ([], [])
    path = small_repo / PATTERN_FILE
    path.write_text("muster\tWort\tx\t-\tx\n", encoding="utf-8")
    git(small_repo, "add", PATTERN_FILE)
    git(small_repo, "commit", "-qm", "muster")
    assert all_rules()[-1] == Rule("Wort", "x")
    path.unlink()
    with pytest.raises(FileNotFoundError):
        all_rules()


def test_export_writes_the_commit_without_the_excluded_paths_and_leaves_the_repo_alone(small_repo, tmp_path):
    (small_repo / "run.sh").write_text("geändert", encoding="utf-8")
    (small_repo / "geheim.txt").write_text("unversioniert", encoding="utf-8")
    before = snapshot(small_repo), git(small_repo, "status", "--porcelain")
    public_export.export(small_repo, tmp_path / "a")
    public_export.export(small_repo, tmp_path / "b")
    written = snapshot(tmp_path / "a")
    assert written == snapshot(tmp_path / "b")
    assert written == {"tools/public_exclude.txt": (b"# Hinweis\n\nCLAUDE.md\nresearch\n", False),
                       "research.md": (b"bleibt", False), "docs/CLAUDE.md": (b"bleibt", False),
                       "über uns.txt": ("Grüße\r\n".encode(), False), "run.sh": (b"#!/bin/sh\n", True)}
    assert (snapshot(small_repo), git(small_repo, "status", "--porcelain")) == before


def test_export_never_touches_a_filled_folder(small_repo, tmp_path):
    target = tmp_path / "voll"
    target.mkdir()
    (target / "alt.txt").write_text("alt", encoding="utf-8")
    with pytest.raises(public_export.ExportError, match="nicht leer"):
        public_export.export(small_repo, target)
    assert snapshot(target) == {"alt.txt": (b"alt", False)}


def test_export_refuses_a_target_inside_the_repo_and_a_file(small_repo, tmp_path):
    with pytest.raises(public_export.ExportError, match="liegt im Repo"):
        public_export.export(small_repo, small_repo / "out")
    (tmp_path / "datei").write_text("x", encoding="utf-8")
    with pytest.raises(public_export.ExportError, match="kein Ordner"):
        public_export.export(small_repo, tmp_path / "datei")


def test_export_refuses_symlinks(small_repo, tmp_path):
    (small_repo / "link").symlink_to("CLAUDE.md")
    git(small_repo, "add", "link")
    git(small_repo, "commit", "-qm", "link")
    with pytest.raises(public_export.ExportError, match="link"):
        public_export.export(small_repo, tmp_path / "out")
    assert not (tmp_path / "out").exists()


def test_the_command_ends_with_one_clear_line_instead_of_a_traceback(tmp_path):
    (tmp_path / "x").touch()
    script = REPO / "tools" / "public_export.py"
    result = subprocess.run([sys.executable, str(script), str(tmp_path)], capture_output=True, text=True)
    assert result.returncode == 1
    assert result.stderr.startswith("Abbruch: ") and result.stderr.count("\n") == 1
