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
# Was ohne Schlüssel hochgeladen werden darf: Name und genau dieser Pfad, beides ohne APK.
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


def uploads_without_the_key(workflow: str) -> list[str]:
    """Uploads, die auch ohne Schlüssel liefen und nicht in WITHOUT_APK stehen."""
    found = []
    for job, text in workflow_jobs(workflow).items():
        job_condition = value(text.split("\n    steps:\n", 1)[0], "if")
        for step in steps_of(text):
            if not re.search(r"uses:.*upload", step) or WITH_KEY in (job_condition, value(step, "if")):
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


def test_signed_apks_are_kept_for_three_days_only():
    # Im öffentlichen Repo kann jeder angemeldete Nutzer Artefakte laden.
    uploads = workflow_jobs()["sign"].split("actions/upload-artifact@")[1:]
    assert [(re.search(r"name:\s*(\S+)", u)[1], re.findall(r"^\s*retention-days:\s*(\d+)\s*$", u, flags=re.M)) for u in uploads] == [
        ("app-release", ["3"]), ("app-debug", ["3"])]


def test_the_guard_for_the_public_repo_learns_the_visibility():
    # Ohne diese Zeile hielte tools/test_public_export.py ein vollständig hochgeladenes Repo für das interne.
    assert "TS_REPO_PRIVATE: ${{ github.event.repository.private }}" in workflow_jobs()["docs-tools"]


def test_without_the_key_no_apk_is_stored():
    # PR aus einem Fork oder Kopie des Repos: auch die nicht unterschriebenen APKs könnte sonst jeder angemeldete Nutzer laden.
    assert [p.name for p in (REPO / ".github" / "workflows").iterdir()] == ["build.yml"]
    assert uploads_without_the_key(WORKFLOW) == []


@pytest.mark.parametrize("step, found", [
    ("with:\n          name: neu\n          path: app/build/outputs/apk/debug/app-debug.apk", ["docs-tools: neu"]),
    ("if: always()\n        with:\n          name: neu\n          path: app/build", ["docs-tools: neu"]),
    ("with:\n          name: room-schemas\n          path: app/build/outputs", ["docs-tools: room-schemas"]),
    ("with:\n          name: room-schemas\n          path: |\n            app/schemas\n            app/build", ["docs-tools: room-schemas"]),
    ("if: " + WITHOUT_KEY + "\n        with:\n          name: neu\n          path: a.apk", ["docs-tools: neu"]),
    ("if: " + WITH_KEY + "\n        with:\n          name: neu\n          path: a.apk", []),
])
def test_a_new_upload_without_the_condition_is_reported(step, found):
    upload = f"      - uses: actions/upload-artifact@x\n        {step}\n"
    assert uploads_without_the_key(WORKFLOW.replace("\n  key:\n", f"\n{upload}  key:\n", 1)) == found


def test_without_the_key_everything_is_built_and_tested_and_the_run_says_so():
    steps = steps_of(workflow_jobs()["android"])
    # Nur das Ablegen und der Hinweis hängen am Schlüssel, kein Bau- oder Testschritt; der Job selbst läuft immer.
    assert [s for s in steps if "needs.key" in s] == steps[-2:]
    assert (value(steps[-2], "if"), value(steps[-1], "if")) == (WITH_KEY, WITHOUT_KEY)
    assert 'run: echo "::notice::Keine APK abgelegt, Schlüssel fehlt."' in steps[-1]
    assert value(workflow_jobs()["android"].split("\n    steps:\n", 1)[0], "if") is None
    assert any("./gradlew assembleDebug assembleRelease testDebugUnitTest" in s for s in steps)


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
