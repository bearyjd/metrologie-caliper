"""The OpenSCAD and CadQuery check (`atelier.scripts`).

The tests that run a script are skipped where the tool is absent; the `scripts` job of CI has both.
"""

import importlib.util
import json
import math
import shutil

import pytest

from atelier import scripts
from atelier.bundle import load

needs_openscad = pytest.mark.skipif(shutil.which("openscad") is None, reason="OpenSCAD is not installed")
needs_cadquery = pytest.mark.skipif(importlib.util.find_spec("cadquery") is None, reason="CadQuery is not installed")

# The block of tests/data is 80.12 x 50.02 x 25.4.
SCAD = "cube([{}, 50.02, 25.4]);\n"
CADQUERY = 'import cadquery as cq\nresult = cq.Workplane("XY").box({}, 50.02, 25.4, centered=False)\n'


def block_with(bundle, scad=SCAD.format(80.12), cadquery=CADQUERY.format(80.12)):
    copy = bundle("block")
    stem = load(copy.path).stem
    for name, text in ((f"{stem}.scad", scad), (f"{stem}_cadquery.py", cadquery)):
        if text is not None:
            copy.add(name, text.encode())
    return copy


def test_the_case_volume_is_that_of_the_shell():
    # Sharp corners (r = 0.01 at least, so take it into account): outer minus pocket minus screen opening.
    values = {"L": 100.0, "W": 50.0, "H": 8.0, "fit": 0.5, "wall": 2.0, "lip": 1.0, "lip_t": 1.0, "corner": 6.0}
    upper, volume = scripts.case_amounts(values)

    def rounded(x, y, r):
        return x * y - (4 - math.pi) * r * r

    assert upper == pytest.approx((105.0, 55.0, 12.0))
    assert volume == pytest.approx(
        rounded(105, 55, 8.5) * 12 - rounded(101, 51, 6.5) * 9 - rounded(99, 49, 5.5) * 1.01
    )


def test_a_bundle_without_its_scripts_fails(bundle):
    failed = [c for c in scripts.check(bundle("block").path) if not c["passed"]]
    assert {c["subject"] for c in failed} == {"ir-0001.scad", "ir-0001_cadquery.py"}
    assert {c["name"] for c in failed} == {"listed in the bundle"}


def test_a_run_that_checked_no_script_fails(bundle, capsys):
    copy = bundle("grid")
    assert scripts.main([str(copy.path)]) == 1
    assert "no OpenSCAD or no CadQuery script was run" in capsys.readouterr().err


@needs_openscad
@needs_cadquery
def test_right_scripts_pass(bundle):
    checks = scripts.check(block_with(bundle).path)
    assert [c for c in checks if not c["passed"]] == []
    assert {(c["subject"], c["name"]) for c in checks} >= {
        (subject, name)
        for subject in ("ir-0001.scad", "ir-0001_cadquery.py")
        for name in ("one solid", "bounding box", "volume", "feature probes")
    }


@needs_openscad
@needs_cadquery
def test_a_wrong_dimension_fails_both(bundle):
    copy = block_with(bundle, scad=SCAD.format(80.62), cadquery=CADQUERY.format(80.62))
    failed = {(c["subject"], c["name"]) for c in scripts.check(copy.path) if not c["passed"]}
    for subject in ("ir-0001.scad", "ir-0001_cadquery.py"):
        assert {(subject, "bounding box"), (subject, "volume")} <= failed


@needs_openscad
@needs_cadquery
@pytest.mark.parametrize("name, text", [("scad", "cube([1, 1, 1);\n"), ("cadquery", "import cadquery as cq\n")])
def test_a_script_that_does_not_run_fails(bundle, name, text):
    checks = scripts.check(block_with(bundle, **{name: text}).path)
    assert [c["name"] for c in checks if not c["passed"]] == ["runs"]


@needs_openscad
@needs_cadquery
def test_expected_probes_are_checked(bundle, tmp_path):
    copy = block_with(bundle)
    expected = json.loads(copy.expected.read_text())
    expected["empty"].append([1.0, 1.0, 1.0])
    path = tmp_path / "block.expected.json"
    path.write_text(json.dumps(expected))
    failed = {(c["subject"], c["name"]) for c in scripts.check(copy.path, path) if not c["passed"]}
    assert failed == {("ir-0001.scad", "expected probes"), ("ir-0001_cadquery.py", "expected probes")}
