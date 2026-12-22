"""Gefälschtes Android-SDK für die Tests von apk_check.py und fetch_apk.py.

Eine „APK“ ist hier eine JSON-Datei mit den Angaben, die apksigner und apkanalyzer melden sollen (fake_apk).
"""
import json
import textwrap

import pytest

import apk_check

SHA = "bd8b38867bebd3f564acb857160a743ba1d9b480"
RUN_NUMBER = 275

FAKE_APKSIGNER = textwrap.dedent('''\
    #!/usr/bin/env python3
    import json, sys
    assert sys.argv[1:3] == ["verify", "--print-certs"]
    apk = json.load(open(sys.argv[-1]))
    if not apk["certs"]:
        sys.stderr.write("DOES NOT VERIFY\\n")
        sys.exit(1)
    for n, cert in enumerate(apk["certs"], 1):
        print(f"Signer #{n} certificate SHA-256 digest: {cert}")
''')
FAKE_APKANALYZER = textwrap.dedent('''\
    #!/usr/bin/env python3
    import json, sys
    assert sys.argv[1:3] == ["manifest", "print"]
    apk = json.load(open(sys.argv[-1]))
    debuggable = 'android:debuggable="true"' if apk["debuggable"] else ""
    print(f"""<?xml version="1.0" encoding="utf-8"?>
    <manifest xmlns:android="http://schemas.android.com/apk/res/android" android:versionCode="{apk['code']}"
        android:versionName="{apk['name']}" package="{apk['package']}"><application {debuggable} /></manifest>""".strip())
''')


def fake_apk(**changes) -> bytes:
    """Eine Endfassung, bei der alles stimmt; changes ändert einzelne Angaben."""
    good = {"certs": [apk_check.CERT_SHA256], "package": "de.ctreitges.locuscraft", "code": RUN_NUMBER,
            "name": f"1.0.0-{SHA[:7]}", "debuggable": False}
    return json.dumps(good | changes).encode()


@pytest.fixture
def sdk(tmp_path, monkeypatch):
    root = tmp_path / "sdk"
    for rel, text in (("build-tools/36.0.0/apksigner", FAKE_APKSIGNER), ("cmdline-tools/latest/bin/apkanalyzer", FAKE_APKANALYZER)):
        tool = root / rel
        tool.parent.mkdir(parents=True)
        tool.write_text(text, encoding="utf-8")
        tool.chmod(0o755)
    monkeypatch.setenv("ANDROID_HOME", str(root))
    monkeypatch.delenv("ANDROID_SDK_ROOT", raising=False)
    monkeypatch.setenv("HOME", str(tmp_path))  # kein echtes SDK aus dem Heimordner
    return root
