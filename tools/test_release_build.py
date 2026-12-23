"""Regeln für build.yml und app/build.gradle.kts, die nur in der CI wirken und sonst unbemerkt verloren gingen."""
import re
import subprocess
from pathlib import Path

import pytest

REPO = Path(__file__).parent.parent
WORKFLOW = (REPO / ".github" / "workflows" / "build.yml").read_text(encoding="utf-8")
GRADLE = (REPO / "app" / "build.gradle.kts").read_text(encoding="utf-8")

WITH_KEY = "needs.key.outputs.present == 'true'"
WITHOUT_KEY = "needs.key.outputs.present != 'true'"
# Schalter für die lokale Unterschrift (docs/setup.md §5), Standard aus.
SWITCHED_ON = WITHOUT_KEY + " && vars.TS_UNSIGNED_APK == 'true'"
# Die einzigen Uploads mit APKs außerhalb von `sign`, Zeile für Zeile. Ohne Schlüssel nur die Release-Fassung: Die
# Debug-Fassung trägt Gradles Wegwerf-Unterschrift und wäre für jeden installierbar, der das Artefakt lädt.
SIGN_INPUT = f"""\
        if: {WITH_KEY}
        with:
          name: unsigned-apks
          path: |
            app/build/outputs/apk/debug/*.apk
            app/build/outputs/apk/release/*.apk
          if-no-files-found: error
          retention-days: 1"""
UNSIGNED_RELEASE = f"""\
        if: {SWITCHED_ON}
        with:
          name: unsigned-release-apk
          path: app/build/outputs/apk/release/*.apk
          if-no-files-found: error
          retention-days: 1"""
# Was immer hochgeladen werden darf: Name und genau dieser Pfad, beides ohne APK.
WITHOUT_APK = {"unit-test-results": "app/build/test-results/testDebugUnitTest", "room-schemas": "app/schemas"}


def workflow_jobs(workflow: str = WORKFLOW) -> dict[str, str]:
    """Jobs aus build.yml als Text je Job (ohne YAML-Bibliothek: Jobs sind die Schlüssel mit zwei Leerzeichen)."""
    body = workflow.split("\njobs:\n", 1)[1]
    names = re.findall(r"^  ([\w-]+):\s*$", body, flags=re.M)
    parts = re.split(r"^  [\w-]+:\s*$", body, flags=re.M)[1:]
    return dict(zip(names, parts))


def steps_of(job: str) -> list[str]:
    lines = [line for line in job.split("\n    steps:\n", 1)[1].splitlines() if not line.lstrip().startswith("#")]
    return re.split(r"^      - ", "\n".join(lines), flags=re.M)[1:]


def value(text: str, key: str) -> str | None:
    found = re.search(rf"^\s*{key}:\s*(.+?)\s*$", text, flags=re.M)
    return found and found[1]


def forbidden_uploads(workflow: str) -> list[str]:
    """Uploads außer denen aus `sign` (Job nur mit Schlüssel), den zwei erlaubten APK-Formen und WITHOUT_APK."""
    found = []
    for job, text in workflow_jobs(workflow).items():
        job_condition = value(text.split("\n    steps:\n", 1)[0], "if")
        for step in steps_of(text):
            if not re.search(r"uses:.*upload", step):
                continue
            if job_condition == WITH_KEY and value(step, "if") is None:
                continue
            if job == "android" and step.partition("\n")[2].rstrip() in (SIGN_INPUT, UNSIGNED_RELEASE):
                continue
            name = value(step, "name")
            if name not in WITHOUT_APK or value(step, "path") != WITHOUT_APK[name]:
                found.append(f"{job}: {name}")
    return found


def test_every_action_is_pinned_to_a_commit_and_names_its_version():
    # Ein Tag wie @v7 lässt sich nachträglich auf anderen Code umbiegen (TS-SEC-09).
    uses = re.findall(r"uses:\s*(.+)", WORKFLOW)
    assert uses
    assert [u for u in uses if not re.fullmatch(r"[\w./-]+@[0-9a-f]{40} # v\d+(\.\d+)*", u.strip())] == []


def test_only_the_signing_job_sees_the_key_and_it_runs_no_build():
    jobs = workflow_jobs()
    assert [name for name, text in jobs.items() if "secrets." in text] == ["key", "sign"]
    assert "secrets." not in WORKFLOW.split("\njobs:\n", 1)[0]
    commands = re.sub(r"^\s*#.*$", "", jobs["sign"], flags=re.M)
    assert "gradle" not in commands.lower()
    assert set(re.findall(r"secrets\.(\w+)", WORKFLOW)) == {"LC_KEYSTORE_BASE64", "LC_KEYSTORE_PASSWORD"}


def test_the_key_job_tells_only_yes_or_no():
    job = workflow_jobs()["key"]
    # Kein fremder Code, und jedes Secret kommt nur als Vergleich mit „leer“ vor.
    assert "uses:" not in job
    assert re.findall(r"^\s*(\w+): (.*secrets.*)$", job, flags=re.M) == [
        ("KEYSTORE", "${{ secrets.LC_KEYSTORE_BASE64 != '' }}"), ("PASSWORD", "${{ secrets.LC_KEYSTORE_PASSWORD != '' }}")]
    assert re.findall(r"^      (\w+): (.+)$", job.split("\n    steps:\n", 1)[0], flags=re.M) == [
        ("present", "${{ steps.ask.outputs.present }}")]


@pytest.mark.parametrize("keystore, password, code, output", [
    ("true", "true", 0, "present=true\n"), ("false", "false", 0, "present=false\n"),
    ("true", "false", 1, ""), ("false", "true", 1, "")])
def test_one_missing_secret_makes_the_run_red(tmp_path, keystore, password, code, output):
    script = re.sub(r"^          ", "", steps_of(workflow_jobs()["key"])[0].split("run: |\n", 1)[1], flags=re.M)
    target = tmp_path / "output"
    target.touch()
    result = subprocess.run(["bash", "-e", "-c", script], capture_output=True, text=True,
                            env={"KEYSTORE": keystore, "PASSWORD": password, "GITHUB_OUTPUT": str(target)})
    assert (result.returncode, target.read_text()) == (code, output)
    assert ("::error::" in result.stdout) == (code == 1)


def test_both_apks_are_uploaded_only_after_tests_and_check():
    # Lauf 48308748985: docs-tools rot, android grün → der rote Lauf hinterließ trotzdem eine signierte APK (TS-SEC-05).
    jobs = workflow_jobs()
    for artifact in ("app-release", "app-debug"):
        assert [n for n, text in jobs.items() if re.search(rf"name:\s*{artifact}\s*$", text, flags=re.M)] == ["sign"]
    needs = re.search(r"^    needs:\s*(.+)$", jobs["sign"], flags=re.M)
    assert needs and set(re.findall(r"[\w-]+", needs.group(1))) == set(jobs) - {"sign"}
    # Kein `if: always()` im Job (erlaubt ist nur die Bedingung zum Schlüssel), und die Prüfung steht vor dem Hochladen.
    assert re.findall(r"^\s*(?:- )?if:\s*(.+)$", jobs["sign"], flags=re.M) == [WITH_KEY]
    assert 0 < jobs["sign"].rindex("tools/apk_check.py") < jobs["sign"].index("actions/upload-artifact")


def ways_to_store_an_apk_after_a_failure(workflow: str) -> list[str]:
    """Stellen in build.yml, durch die ein roter Lauf trotzdem eine nicht unterschriebene APK ablegen könnte."""
    android = workflow_jobs(workflow)["android"]
    found = []
    needs = value(android.split("\n    steps:\n", 1)[0], "needs")
    if "docs-tools" not in re.findall(r"[\w-]+", needs or ""):
        found.append("android wartet nicht auf docs-tools")
    if "continue-on-error" in re.sub(r"^\s*#.*$", "", workflow, flags=re.M):
        found.append("continue-on-error")
    # Der ganze Befehl samt Folgezeilen: genau ein Aufruf ohne Zusatz wie `|| true`, der den Fehler verschluckt.
    commands = [" ".join(run.split()) for step in steps_of(android)
                for run in re.findall(r"^(?:        )?run:(.*(?:\n {9,}.*)*)", step, flags=re.M) if "gradlew" in run]
    if len(commands) != 1 or not re.fullmatch(r"\./gradlew( [\w-]+)+", commands[0]):
        found.append("Gradle-Aufruf")
    for step in steps_of(android):
        # always(), failure() und cancelled() heben auf, dass ein Schritt nur nach lauter grünen läuft.
        if value(step, "name") in ("unsigned-apks", "unsigned-release-apk") and "(" in (value(step, "if") or ""):
            found.append(f"Bedingung an {value(step, 'name')}")
    return found


def test_a_failed_run_stores_no_apk():
    assert ways_to_store_an_apk_after_a_failure(WORKFLOW) == []


GRADLE_CALL = "run: ./gradlew assembleDebug assembleRelease testDebugUnitTest --stacktrace"


@pytest.mark.parametrize("old, new, found", [
    pytest.param("    needs: [docs-tools, key]\n", "    needs: [key]\n", "android wartet nicht auf docs-tools", id="needs-without-docs-tools"),
    pytest.param("    needs: [docs-tools, key]\n", "", "android wartet nicht auf docs-tools", id="no-needs"),
    pytest.param("  android:\n", "  android:\n    continue-on-error: true\n", "continue-on-error", id="job-goes-on"),
    pytest.param("  docs-tools:\n", "  docs-tools:\n    continue-on-error: true\n", "continue-on-error", id="docs-tools-goes-on"),
    pytest.param(GRADLE_CALL, GRADLE_CALL + "\n        continue-on-error: true", "continue-on-error", id="gradle-step-goes-on"),
    pytest.param("      - name: Room-Schemas eingecheckt und aktuell\n",
                 "      - name: Room-Schemas eingecheckt und aktuell\n        continue-on-error: true\n", "continue-on-error",
                 id="later-step-goes-on"),
    pytest.param(GRADLE_CALL, GRADLE_CALL + " || true", "Gradle-Aufruf", id="or-true"),
    pytest.param(GRADLE_CALL, GRADLE_CALL + " || :", "Gradle-Aufruf", id="or-colon"),
    pytest.param(GRADLE_CALL, GRADLE_CALL + "\n          || true", "Gradle-Aufruf", id="or-true-on-the-next-line"),
    pytest.param(SIGN_INPUT, SIGN_INPUT.replace(WITH_KEY, "always() && " + WITH_KEY), "Bedingung an unsigned-apks", id="always-both-apks"),
    pytest.param(UNSIGNED_RELEASE, UNSIGNED_RELEASE.replace(SWITCHED_ON, "always() && " + SWITCHED_ON),
                 "Bedingung an unsigned-release-apk", id="always-release-apk"),
])
def test_every_way_to_store_an_apk_after_a_failure_is_reported(old, new, found):
    assert WORKFLOW.count(old) == 1
    assert ways_to_store_an_apk_after_a_failure(WORKFLOW.replace(old, new)) == [found]


def test_steps_that_only_print_numbers_may_ignore_errors():
    assert "|| true" in WORKFLOW
    printing = "      - run: grep -ho 'ZAHL[^<]*' bericht.xml || true\n"
    changed = WORKFLOW.replace("      - name: Kontrast-Test T2", printing + "      - name: Kontrast-Test T2", 1)
    assert changed != WORKFLOW
    assert ways_to_store_an_apk_after_a_failure(changed) == []


TESTS = REPO / "app" / "src" / "test" / "java" / "de" / "ctreitges" / "locuscraft"
TEST_FUNCTION = re.compile(r"@Test\b(?:\([^)]*\))?(?:\s|//[^\n]*|@\w+(?:\([^)]*\))?)*fun\s+(\w+)\(")


def reports_read_by(step: str) -> list[str]:
    """Testklassen, deren Bericht ein Beleg-Schritt liest (`ui.SearchUiTest`), auch über `for c in …` und `$(n …)`."""
    named = [c for group in re.findall(r"for c in ([^;]+);", step) for c in group.split()] + re.findall(r"\$\(n ([\w.]+)\)", step)
    found = []
    for report in re.findall(r"TEST-de\.ctreitges\.locuscraft\.([\w.$*]+)\.xml", step):
        found += [re.sub(r"\$\w+", name, report) for name in named] if "$" in report else [report]
    return found


def sources_of(report: str) -> list[str]:
    """Quelltext der Klasse (`*` = alle im Paket). Eine Datei kann mehrere Klassen enthalten (CompassTest.kt)."""
    package, _, name = report.rpartition(".")
    texts = [file.read_text(encoding="utf-8") for file in (TESTS / package.replace(".", "/")).glob("*.kt")]
    return [text for text in texts if name == "*" or re.search(rf"^class {name}\b", text, flags=re.M)]


def missing_evidence(workflow: str) -> list[str]:
    """Was die Beleg-Schritte verlangen und der Testquelltext nicht hat: Klassen, und Tests in den gelesenen Klassen."""
    missing = []
    for step in steps_of(workflow_jobs(workflow)["android"]):
        tests = set()
        for report in reports_read_by(step):
            sources = sources_of(report)
            if not sources:
                missing.append(report)
            for source in sources:
                tests |= set(TEST_FUNCTION.findall(source))
        missing += [name for name in re.findall(r'name="([^"]*)"', step) if name not in tests]
    return missing


def test_the_evidence_steps_name_only_tests_that_exist():
    # Lauf 51068617242: Bau und alle Tests grün, aber ein umbenannter Test ließ den Beleg-Schritt scheitern, also keine APK.
    assert missing_evidence(WORKFLOW) == []
    # Kein Schritt, der einen bestimmten Bericht liest, rutscht ungeprüft durch.
    reading = [step for step in steps_of(workflow_jobs()["android"]) if "TEST-" in step]
    assert reading and all(reports_read_by(step) for step in reading)


@pytest.mark.parametrize("old, new, missing", [
    pytest.param("onlyKnownFilesUseTheNetwork", "onlySearchAndTileDownloadUseTheNetwork", "onlySearchAndTileDownloadUseTheNetwork", id="old-name"),
    # Den Test gibt es, aber in einer Klasse, deren Bericht der Schritt nicht liest.
    pytest.param('name="containerSizedLibrary"', 'name="onlyKnownFilesUseTheNetwork"', "onlyKnownFilesUseTheNetwork", id="other-class"),
    # Eine Hilfsfunktion ohne @Test steht in keinem Bericht.
    pytest.param("onlyKnownFilesUseTheNetwork", "code", "code", id="no-test"),
    pytest.param("locuscraft.ui.SearchUiTest.xml", "locuscraft.ui.SearchTest.xml", "ui.SearchTest", id="class-by-path"),
    pytest.param("backup.SafeSaveTest", "backup.SaveTest", "backup.SaveTest", id="class-in-a-loop"),
    pytest.param("$(n DeviationTest)", "$(n OffRouteTest)", "navigation.OffRouteTest", id="class-as-an-argument"),
    pytest.param("locuscraft.search.*.xml", "locuscraft.finder.*.xml", "finder.*", id="empty-package"),
])
def test_a_renamed_test_or_class_is_reported(old, new, missing):
    assert WORKFLOW.count(old) == 1
    assert missing in missing_evidence(WORKFLOW.replace(old, new))


REPORTS = "app/build/test-results/testDebugUnitTest"


def script_of(step: str) -> str:
    return re.sub(r"^          ", "", step.split("run: |\n", 1)[1], flags=re.M)


def named_reports(step: str) -> list[str]:
    return [report for report in dict.fromkeys(reports_read_by(step)) if not report.endswith("*")]


def write_reports(folder: Path, step: str) -> None:
    """Grüne Berichte für alles, was der Schritt liest. Jeder enthält alle verlangten Testnamen und Ausgabezeilen."""
    tests = "".join(f'<testcase {name} />' for name in re.findall(r'name="[^"]*"', step)) + '<testcase name="other" />'
    lines = "".join(f"{text}1\n" for text in re.findall(r"grep -ho '([^'\[]+)\[", step))
    (folder / REPORTS).mkdir(parents=True)
    for report in reports_read_by(step):
        name = report.replace("*", "AnyTest")
        (folder / REPORTS / f"TEST-de.ctreitges.locuscraft.{name}.xml").write_text(f"{tests}\n{lines}", encoding="utf-8")


def run_step(step: str, folder: Path) -> subprocess.CompletedProcess:
    # Wie GitHub ohne `shell:`: bash -e auf eine Datei, ohne pipefail.
    script = folder / "step.sh"
    script.write_text(script_of(step), encoding="utf-8")
    return subprocess.run(["bash", "-e", str(script)], capture_output=True, encoding="utf-8", cwd=folder)


EVIDENCE = [step for step in steps_of(workflow_jobs()["android"]) if "TEST-" in step and "run: |" in step]


def label(item: object) -> str:
    return value(item, "name").split(" (")[0] if "\n" in str(item) else str(item)


def test_the_compass_step_is_among_the_executed_ones():
    assert "Kompass-Tests" in [label(step) for step in EVIDENCE]


@pytest.mark.parametrize("step", EVIDENCE, ids=label)
def test_an_evidence_step_is_green_with_all_reports(tmp_path, step):
    write_reports(tmp_path, step)
    result = run_step(step, tmp_path)
    assert (result.returncode, result.stderr) == (0, "")


@pytest.mark.parametrize("step, report", [(s, r) for s in EVIDENCE for r in named_reports(s)], ids=label)
def test_an_evidence_step_is_red_without_one_report(tmp_path, step, report):
    # `$((t + $(n $c)))` verschluckte das exit in n: Der Kompass-Schritt meldete 14 statt 52 Tests und blieb grün.
    write_reports(tmp_path, step)
    (tmp_path / REPORTS / f"TEST-de.ctreitges.locuscraft.{report}.xml").unlink()
    assert run_step(step, tmp_path).returncode != 0


@pytest.mark.parametrize("step, report", [(s, r) for s in EVIDENCE if "skipped" in s for r in named_reports(s)], ids=label)
def test_an_evidence_step_is_red_with_a_skipped_test(tmp_path, step, report):
    write_reports(tmp_path, step)
    with (tmp_path / REPORTS / f"TEST-de.ctreitges.locuscraft.{report}.xml").open("a", encoding="utf-8") as file:
        file.write('<testcase name="later"><skipped /></testcase>\n')
    assert run_step(step, tmp_path).returncode != 0


def test_signed_apks_are_kept_for_three_days_only():
    # Im öffentlichen Repo kann jeder angemeldete Nutzer Artefakte laden.
    uploads = workflow_jobs()["sign"].split("actions/upload-artifact@")[1:]
    assert [(re.search(r"name:\s*(\S+)", u)[1], re.findall(r"^\s*retention-days:\s*(\d+)\s*$", u, flags=re.M)) for u in uploads] == [
        ("app-release", ["3"]), ("app-debug", ["3"])]


def test_the_guard_for_the_public_repo_learns_the_visibility():
    # Ohne diese Zeile hielte tools/test_public_export.py ein vollständig hochgeladenes Repo für das interne.
    assert "TS_REPO_PRIVATE: ${{ github.event.repository.private }}" in workflow_jobs()["docs-tools"]


def test_without_the_key_no_apk_is_stored_unless_the_switch_is_on():
    # PR aus einem Fork oder Kopie des Repos: auch die nicht unterschriebenen APKs könnte sonst jeder angemeldete Nutzer laden.
    assert [p.name for p in (REPO / ".github" / "workflows").iterdir()] == ["build.yml"]
    assert forbidden_uploads(WORKFLOW) == []
    for allowed in (SIGN_INPUT, UNSIGNED_RELEASE):
        assert WORKFLOW.count(allowed + "\n") == 1
    # Der Schalter wirkt nur an diesem Upload und im Text des Hinweises.
    assert WORKFLOW.count("vars.") == 2


@pytest.mark.parametrize("step, found", [
    ("with:\n          name: neu\n          path: app/build/outputs/apk/debug/app-debug.apk", ["docs-tools: neu"]),
    ("if: always()\n        with:\n          name: neu\n          path: app/build", ["docs-tools: neu"]),
    ("with:\n          name: room-schemas\n          path: app/build/outputs", ["docs-tools: room-schemas"]),
    ("with:\n          name: room-schemas\n          path: |\n            app/schemas\n            app/build", ["docs-tools: room-schemas"]),
    ("if: " + WITHOUT_KEY + "\n        with:\n          name: neu\n          path: a.apk", ["docs-tools: neu"]),
    ("if: " + WITH_KEY + "\n        with:\n          name: neu\n          path: a.apk", ["docs-tools: neu"]),
    (UNSIGNED_RELEASE.lstrip(), ["docs-tools: unsigned-release-apk"]),
])
def test_a_new_upload_without_the_condition_is_reported(step, found):
    upload = f"      - uses: actions/upload-artifact@x\n        {step}\n"
    assert forbidden_uploads(WORKFLOW.replace("\n  key:\n", f"\n{upload}  key:\n", 1)) == found


RELEASE_PATH = "path: app/build/outputs/apk/release/*.apk"


@pytest.mark.parametrize("old, new", [
    pytest.param(RELEASE_PATH, "path: app/build/outputs/apk/debug/*.apk", id="debug-path"),
    pytest.param(RELEASE_PATH, "path: app/build/outputs/apk/*/*.apk", id="path-for-both"),
    pytest.param(RELEASE_PATH, "path: |\n            app/build/outputs/apk/release/*.apk\n            app/build/outputs/apk/debug/*.apk",
                 id="second-path"),
    pytest.param(SWITCHED_ON, "always()", id="always"),
    pytest.param(SWITCHED_ON, "always() && " + SWITCHED_ON, id="always-and-switch"),
    pytest.param(f"        if: {SWITCHED_ON}\n", "", id="no-condition"),
    pytest.param(SWITCHED_ON, WITHOUT_KEY, id="without-switch"),
    pytest.param(SWITCHED_ON, "vars.TS_UNSIGNED_APK == 'true'", id="without-key-check"),
    pytest.param(SWITCHED_ON, SWITCHED_ON.replace("&&", "||"), id="or"),
    pytest.param(SWITCHED_ON, SWITCHED_ON.replace("== 'true'", "!= 'false'"), id="on-by-default"),
    pytest.param("vars.TS_UNSIGNED_APK", "vars.TS_UNSIGNED", id="other-variable"),
    pytest.param("retention-days: 1", "retention-days: 3", id="kept-longer"),
    pytest.param("          retention-days: 1", "", id="kept-for-the-default-time"),
])
def test_every_other_form_of_the_unsigned_upload_is_reported(old, new):
    assert UNSIGNED_RELEASE.count(old) == 1
    changed = WORKFLOW.replace(UNSIGNED_RELEASE, UNSIGNED_RELEASE.replace(old, new))
    assert changed != WORKFLOW
    assert forbidden_uploads(changed) == ["android: unsigned-release-apk"]


@pytest.mark.parametrize("old, new, found", [
    pytest.param(SIGN_INPUT, SIGN_INPUT.replace(WITH_KEY, SWITCHED_ON), ["android: unsigned-apks"], id="upload-of-both-apks"),
    pytest.param(f"    if: {WITH_KEY}\n    runs-on", f"    if: {SWITCHED_ON}\n    runs-on",
                 ["sign: app-release", "sign: app-debug"], id="job-sign"),
    pytest.param("        with:\n          name: app-debug", f"        if: {SWITCHED_ON}\n        with:\n          name: app-debug",
                 ["sign: app-debug"], id="upload-in-sign"),
])
def test_the_switch_is_reported_anywhere_else(old, new, found):
    assert WORKFLOW.count(old) == 1
    assert forbidden_uploads(WORKFLOW.replace(old, new)) == found


def test_without_the_key_everything_is_built_and_tested_and_the_run_says_so():
    steps = steps_of(workflow_jobs()["android"])
    # Nur das Ablegen und der Hinweis hängen am Schlüssel, kein Bau- oder Testschritt; der Job selbst läuft immer.
    assert [s for s in steps if "needs.key" in s] == steps[-3:]
    assert [value(s, "if") for s in steps[-3:]] == [WITH_KEY, SWITCHED_ON, WITHOUT_KEY]
    assert value(workflow_jobs()["android"].split("\n    steps:\n", 1)[0], "if") is None
    assert any("./gradlew assembleDebug assembleRelease testDebugUnitTest" in s for s in steps)


@pytest.mark.parametrize("switch, notice", [
    ("false", "Keine APK abgelegt, Schlüssel fehlt."),
    ("true", "Unsignierte Release-APK abgelegt (Schalter TS_UNSIGNED_APK), nicht installierbar ohne Signatur"),
])
def test_the_notice_says_whether_an_apk_was_stored(switch, notice):
    step = steps_of(workflow_jobs()["android"])[-1]
    # Derselbe Vergleich wie am Upload: GitHub beachtet dabei Groß- und Kleinschreibung nicht, die Shell schon.
    assert value(step, "SWITCH") == "${{ vars.TS_UNSIGNED_APK == 'true' }}"
    script = re.sub(r"^          ", "", step.split("run: |\n", 1)[1], flags=re.M)
    result = subprocess.run(["bash", "-e", "-c", script], capture_output=True, encoding="utf-8", env={"SWITCH": switch})
    assert (result.returncode, result.stdout) == (0, f"::notice::{notice}\n")


def test_no_secret_reaches_the_log():
    commands = re.sub(r"^\s*#.*$", "", workflow_jobs()["sign"], flags=re.M)
    assert "set -x" not in commands
    for name in ("KEYSTORE_BASE64", "LC_KEYSTORE_PASSWORD"):
        assert not re.search(r"\$\{#" + name, commands), f"Länge von {name}"
        # Als Wert nur in die Schlüsseldatei; das Passwort liest apksigner selbst aus der Umgebung.
        used = [line.strip() for line in commands.splitlines() if re.search(r"\$\{?" + name, line)]
        assert used == (['echo "$KEYSTORE_BASE64" | base64 -d > "$keystore"'] if name == "KEYSTORE_BASE64" else [])


def test_newer_pushes_cancel_the_outdated_run_of_the_same_branch():
    head = WORKFLOW.split("\njobs:\n", 1)[0]
    block = re.search(r"^concurrency:\n((?:  .*\n)+)", head, flags=re.M)
    assert block and "${{ github.ref }}" in block.group(1) and "cancel-in-progress: true" in block.group(1)


def test_a_push_to_a_feature_branch_starts_no_run():
    triggers = WORKFLOW.split("\non:\n", 1)[1].split("\npermissions:", 1)[0]
    assert re.findall(r"^  (\w+):", triggers, flags=re.M) == ["push", "pull_request"]
    assert "push: { branches: [main] }" in triggers


def test_the_version_comes_from_the_run_and_the_commit():
    assert "TS_VERSION_CODE: ${{ github.run_number }}" in WORKFLOW
    assert "assembleRelease" in workflow_jobs()["android"]
    assert re.search(r'versionCode = .*"TS_VERSION_CODE"', GRADLE)
    assert re.search(r'versionName = .*"TS_COMMIT"|"TS_COMMIT".*\n.*versionName = ', GRADLE)
    # Paketname und Schlüssel bleiben: sonst wäre es für das Handy eine andere App ohne die alten Daten.
    assert 'applicationId = "de.ctreitges.locuscraft"' in GRADLE
