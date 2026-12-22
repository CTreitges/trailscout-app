"""Draws reference.png from svg/ with Chromium (needs a local browser, therefore not part of CI).

Usage: python3 -X utf8 tools/ts_icons_ref/reference.py <chromium>
"""
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import ts_icons as ti
from test_ts_icons import CELL, COLUMNS, ICONS

colors = ti.palette()
cells = "".join(f'<div style="width:{CELL}px;height:{CELL}px;background:{colors[ti.background(n)]}">'
                + (HERE / "svg" / f"{n}.svg").read_text(encoding="utf-8") + "</div>" for n in ICONS)
page = (f'<!doctype html><meta charset="utf-8"><style>*{{margin:0}}body{{width:{COLUMNS * CELL}px;display:flex;flex-wrap:wrap}}'
        f"svg{{display:block;width:{CELL}px;height:{CELL}px}}</style>{cells}")
rows = -(-len(ICONS) // COLUMNS)
with tempfile.TemporaryDirectory(dir=Path.home() / ".cache") as tmp:
    html = Path(tmp) / "sheet.html"
    html.write_text(page, encoding="utf-8")
    subprocess.run([sys.argv[1], "--headless", "--no-sandbox", "--hide-scrollbars", "--force-device-scale-factor=1",
                    f"--window-size={COLUMNS * CELL},{rows * CELL}", f"--screenshot={HERE / 'reference.png'}", html.as_uri()],
                   check=True, capture_output=True, timeout=120)
