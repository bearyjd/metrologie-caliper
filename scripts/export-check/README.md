# Export check

Builds or reads every file the app exports, with the real tools, and compares it with values worked out from the input sizes
(BACKLOG E6-6; MVP AC-14 and the scriptable part of AC-16; Experiment 12). CI runs it in `.github/workflows/export-check.yml`.

| File | Tool | Checked |
|---|---|---|
| `.scad`, `_phone_case.scad`, `_outline_case.scad` | OpenSCAD in a container, warnings are errors | unedited, and with one parameter changed: volume, bounding box, holes |
| `_cadquery.py`, `_build123d.py` | CadQuery, build123d | the same, and that the result is one valid solid |
| `.stl`, `.3mf` | reader in `check.py` | closed surface, volume, bounding box, holes |
| `.dxf` | ezdxf (read and audit) | outline, holes, slot ends, dimension text, dimension lines and arrowheads |
| `.svg` | XML | the same |
| `export.json`, `readings.*` | JSON, CSV | every file listed with its hash; both files hold the same readings |

Limits: volume 0.1 %, each face of the bounding box 0.05 mm (AC-14). If the check fails, fix the exporter, not the limit.

**What the values are compared with.** Block, plates (2 x 2, other grids, one hole, holes without a shared grid or diameter), slot plate, L-bracket, cylinder, hollow cylinder (through and blind), stepped shaft, the plain phone
case and the plain outline cases have an analytic value: a formula in `check.py`, written without the exporter's code. For the hollow
cylinders and the shafts the centre of mass and every corner of the section (0.05 mm) are compared as well: volume and box do not show a
bore open at the wrong end, and hardly show a small step of the wrong diameter. A case with sketched cut-outs or a bump-out has none. Its
script is compared with the app's own mesh and the report says `ON-DEVICE MESH (no analytic value)`; that shows that the two
agree, not that either is right. The centre of mass is compared too (0.05 mm), which notices a cut-out in the wrong place only when it
is off by a millimetre or more; a smaller shift of a cut-out is not noticed. For plates, block and bracket every corner point must lie
on a corner of the outline or on the wall of an expected hole or slot (0.05 mm).

**What it does not show.** Nothing is opened in FreeCAD, LibreCAD or a slicer, and nothing is printed. All sizes are made up. The
FreeCAD macro is not run (E6-7). A template the exporter refuses would have no files, and the report would list it; today there is
none. Of the plate grids only the ones listed as cases are built with the CAD programs.

## Run it

```sh
. scripts/env.sh
./gradlew :session:exportCheckFiles
for tool in cadquery build123d check; do      # Python 3.12, Linux x86_64
    python3.12 -m venv /tmp/export-check/$tool
    /tmp/export-check/$tool/bin/pip install --no-deps --only-binary :all: --require-hashes -r scripts/export-check/$tool.lock
done
/tmp/export-check/check/bin/python scripts/export-check/check.py session/build/export-check \
    --cadquery-python /tmp/export-check/cadquery/bin/python --build123d-python /tmp/export-check/build123d/bin/python
```

Docker or Podman must be available. Add `--self-test` to corrupt one dimension at a time by 0.2 mm (a camera opening by 3 mm); it fails if one is not noticed.

To change a version, edit the `.in` file and run
`uv pip compile --python-version 3.12 --python-platform x86_64-manylinux_2_31 --generate-hashes X.in -o X.lock`.
