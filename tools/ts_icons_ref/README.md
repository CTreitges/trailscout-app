# Vorlagen der eigenen Zeichen (`ic_ts_*`)

- `svg/`: Vorlagen im 24er-Raster, Dateiname wie das Drawable. Jede Zahl steht einzeln, je Bogen ein Befehl mit getrennten Flags.
- `reference.png`: dieselben Vorlagen, von Chromium gezeichnet (96 px je Zeichen). `tools/test_ts_icons.py` vergleicht die Drawables damit.

Nach einer Änderung an `svg/`:

1. `python3 -X utf8 tools/ts_icons.py write` (Drawables neu schreiben)
2. `python3 -X utf8 tools/ts_icons_ref/reference.py <chromium>` (Vergleichsbild neu zeichnen)
3. `python3 -m pytest tools/test_ts_icons.py -q`
