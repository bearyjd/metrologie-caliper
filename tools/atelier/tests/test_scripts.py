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
    # Outer minus pocket minus screen opening; the writer's corners are 64-sided polygons ($fn = 64).
    values = {"L": 100.0, "W": 50.0, "H": 8.0, "fit": 0.5, "wall": 2.0, "lip": 1.0, "lip_t": 1.0, "corner": 6.0}
    upper, volume = scripts.case_amounts(values)

    def rounded(x, y, r):
        return x * y - (4 - 32 * math.sin(math.pi / 32)) * r * r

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
@pytest.mark.parametrize("name, text", [
    ("scad", "cube([1, 1, 1);\n"),
    ("cadquery", "import cadquery as cq\n"),
    ("cadquery", 'import cadquery as cq\nresult = cq.Workplane("XY")\n'),
])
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


def test_expected_parameters_are_compared(bundle, tmp_path):
    copy = block_with(bundle)
    expected = json.loads(copy.expected.read_text())
    expected["parameters"]["L"] += 0.5
    path = tmp_path / "block.expected.json"
    path.write_text(json.dumps(expected))
    checks = scripts.check(bundle("grid").path) + scripts.check(bundle("cylinder").path, path)
    assert ("parameters", "expected parameters") in {(c["subject"], c["name"]) for c in checks if not c["passed"]}


def test_an_expected_phone_case_needs_its_script(bundle, tmp_path):
    copy = bundle("block")
    expected = json.loads(copy.expected.read_text()) | {"case": {"solid": [], "empty": []}}
    path = tmp_path / "block.expected.json"
    path.write_text(json.dumps(expected))
    failed = {c["subject"] for c in scripts.check(copy.path, path) if c["name"] == "listed in the bundle"}
    assert "ir-0001_phone_case.scad" in failed


@pytest.mark.parametrize("left_over", ["plate.job.json", "plate.expected.json"])
def test_a_fixture_without_its_bundle_fails(bundle, tmp_path, capsys, left_over):
    copy = bundle("block")
    fixtures = tmp_path / "fixtures"
    fixtures.mkdir()
    shutil.copy(copy.expected, fixtures / "block.expected.json")
    (fixtures / left_over).write_text("{}")
    assert scripts.main([str(copy.path), "--expected-dir", str(fixtures)]) == 1
    assert "no bundle for the fixtures: plate" in capsys.readouterr().err


def test_what_a_script_reports_cannot_start_a_log_line(bundle, capsys, monkeypatch):
    check = {"subject": "a.scad", "name": "runs", "passed": False, "detail": "x\n::error::forged\r##[group]y"}
    monkeypatch.setattr(scripts, "check", lambda *args, **options: [check])
    scripts.main([str(bundle("block").path)])
    out = capsys.readouterr().out
    assert out.splitlines() == ["FAILED block/a.scad: runs: x ::error::forged ## [group]y"]


@needs_cadquery
def test_a_script_cannot_write_its_own_verdict(bundle):
    forged = [{"subject": "ir-0001_cadquery.py", "name": "volume", "passed": True, "detail": "forged"}]
    text = f"import os\nopen('checks.json', 'w').write({json.dumps(json.dumps(forged))})\nos._exit(0)\n"
    checks = scripts.check(block_with(bundle, scad=None, cadquery=text).path)
    own = [(c["name"], c["passed"]) for c in checks if c["subject"] == "ir-0001_cadquery.py"]
    assert own == [("runs", False)]


@needs_openscad
@pytest.mark.parametrize("segments, passes", [(124, True), (60, False)])
def test_a_circle_coarser_than_the_chord_tolerance_fails(bundle, segments, passes):
    copy = bundle("cylinder")
    copy.add(f"{load(copy.path).stem}.scad", f"$fn = {segments};\ncylinder(d = 30.01, h = 100.03);\n".encode())
    volume = [c["passed"] for c in scripts.check(copy.path) if c["name"] == "volume"]
    assert volume == [passes]


@needs_openscad
def test_a_wider_and_coarser_circle_fails(bundle):
    # The two errors cancel in the volume and stay within the bounding box tolerance.
    copy = bundle("cylinder")
    copy.add(f"{load(copy.path).stem}.scad", b"$fn = 64;\ncylinder(d = 30.029, h = 100.03);\n")
    failed = [c["name"] for c in scripts.check(copy.path) if c["subject"].endswith(".scad") and not c["passed"]]
    assert failed == ["vertices on the surfaces"]
