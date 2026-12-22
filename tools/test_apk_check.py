"""Tests für apk_check.py: Was nicht genau die eigene, geprüfte Endfassung ist, wird mit Grund abgelehnt."""
import pytest

import apk_check
from conftest import RUN_NUMBER, SHA, fake_apk

OTHER_CERT = "a" * 64


def check(tmp_path, content: bytes, *flags: str) -> int:
    apk = tmp_path / "app.apk"
    apk.write_bytes(content)
    return apk_check.main([str(apk), "--version-code", str(RUN_NUMBER), "--commit", SHA, *flags])


def test_the_release_is_accepted_and_names_its_version(sdk, tmp_path, capsys):
    assert check(tmp_path, fake_apk()) == 0
    out = capsys.readouterr().out
    assert out.startswith("ok: ") and "1.0.0-bd8b388 (275)" in out and "Endfassung" in out


@pytest.mark.parametrize("changes, reason", [
    ({"certs": [OTHER_CERT]}, "Fremde Signatur"),
    ({"certs": [apk_check.CERT_SHA256, OTHER_CERT]}, "Fremde Signatur"),  # zweiter Unterzeichner
    ({"certs": []}, "DOES NOT VERIFY"),  # unsigniert oder nachträglich verändert
    ({"package": "de.example.other"}, "Paket de.example.other"),
    ({"code": 1}, "versionCode 1, erwartet 275"),  # die alte feste Nummer
    ({"name": "1.0.0-1234567"}, "gehört nicht zu Commit bd8b388"),
    ({"name": "0.1.0"}, "gehört nicht zu Commit bd8b388"),
    ({"debuggable": True}, "per USB auslesbar"),
])
def test_every_deviation_is_refused_with_its_reason(sdk, tmp_path, capsys, changes, reason):
    assert check(tmp_path, fake_apk(**changes)) == 1
    captured = capsys.readouterr()
    assert "ok" not in captured.out
    assert reason in captured.err


def test_the_debug_build_is_accepted_only_on_request(sdk, tmp_path, capsys):
    assert check(tmp_path, fake_apk(debuggable=True), "--debug") == 0
    assert "Entwickler-Fassung" in capsys.readouterr().out
    assert check(tmp_path, fake_apk(), "--debug") == 1


@pytest.mark.parametrize("missing", ["build-tools/36.0.0/apksigner", "cmdline-tools/latest/bin/apkanalyzer"])
def test_without_the_android_tools_nothing_passes(sdk, tmp_path, capsys, missing):
    (sdk / missing).unlink()
    assert check(tmp_path, fake_apk()) == 1
    captured = capsys.readouterr()
    assert "ok" not in captured.out and "ANDROID_HOME" in captured.err


def test_the_newest_build_tools_are_used(sdk):
    for version in ("9.0.0", "35.0.1"):
        old = sdk / "build-tools" / version / "apksigner"
        old.parent.mkdir()
        old.touch()
    assert apk_check.sdk_tool("apksigner", "build-tools/*").parent.name == "36.0.0"
