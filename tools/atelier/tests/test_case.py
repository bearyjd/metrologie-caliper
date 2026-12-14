"""The phone case: the allow-list for its script, and the comparison of its geometry.

The device meshes here are stand-ins tessellated from the script itself; CI compares the real on-device meshes of
the bench bundles. The two scripts in data/case are kept equal to the writer's output by a jvmTest of `export`.
"""

import json
import struct
import zipfile
from pathlib import Path

import numpy as np
import pytest
from build123d import Mesher

from atelier.allowlist import ScriptRefused, validate, validate_case
from atelier.meshes import read_3mf
from conftest import DATA

PLAIN = (DATA / "case" / "plain.py").read_text()
SKETCHED = (DATA / "case" / "sketched.py").read_text()
PART = (DATA / "block" / "ir-0001_build123d.py").read_text()


def test_accepts_the_plain_case():
    _, values, cuts = validate_case(PLAIN)
    assert values == {"L": 80.12, "W": 50.02, "H": 25.4, "fit": 0.3, "wall": 1.6, "lip": 0.8, "lip_t": 1.2, "corner": 8}
    assert cuts == []


def test_accepts_the_sketched_case_and_evaluates_its_boxes():
    _, values, cuts = validate_case(SKETCHED)
    assert values["corner"] == 9.5 and values["cut_margin"] == 1
    assert len(cuts) == 5
    # Camera of the sketch: x -35..-15, y -20..-5 about the centre, mirrored, with 1 mm margin, through the back.
    cx, cy = (80.12 + 0.6 + 3.2) / 2, (50.02 + 0.6 + 3.2) / 2
    low, size = cuts[0]
    assert low == pytest.approx((cx + 15 - 1, cy + 5 - 1, -1))
    assert size == pytest.approx((22, 17, 3.6))
    # The button on the picture's right opens the wall at x = 0.
    low, size = cuts[1]
    assert low[0] == -1 and size[0] == pytest.approx(1.6 + 0.3 + 1 + 1)


def test_the_two_grammars_do_not_overlap():
    with pytest.raises(ScriptRefused):
        validate(PLAIN)
    with pytest.raises(ScriptRefused):
        validate_case(PART)


CAMERA = "    with Locations((cx - -15 - cut_margin, cy - -5 - cut_margin, -1)):"
BOX = "align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)"
LAST = "result = part.part"
ONE_CUT = SKETCHED[SKETCHED.index("    # CAMERA"):SKETCHED.index("    # BUTTON")]

HOSTILE = {
    "import os": SKETCHED + "\nimport os\n",
    "other star import": SKETCHED.replace("from build123d import *", "from os import *"),
    "call in parameter": SKETCHED.replace("L = 80.12 ", "L = max(80, 1) "),
    "string parameter": SKETCHED.replace("fit = 0.3 ", "fit = 'x' "),
    "negative wall": SKETCHED.replace("wall = 1.6 ", "wall = -1.6 "),
    "zero wall": SKETCHED.replace("wall = 1.6 ", "wall = 0 "),
    "huge value": SKETCHED.replace("H = 25.4 ", "H = 1e9 "),
    "parameter renamed": SKETCHED.replace("lip_t = 1.2 ", "max = 1.2 "),
    "extra parameter": SKETCHED.replace("corner = 9.5", "Box = 1\ncorner = 9.5"),
    "changed expression": SKETCHED.replace("cav_l = L + 2 * fit", "cav_l = L + 3 * fit"),
    "dunder in expression": SKETCHED.replace("cx = out_l / 2", "cx = __import__('os')"),
    "rebound max": SKETCHED.replace("cx = out_l / 2", "cx = out_l / 2\nmax = min"),
    "power": SKETCHED.replace("cy = out_w / 2", "cy = out_w ** 99999999"),
    "other shape": SKETCHED.replace("RectangleRounded(out_l, out_w, outer_r)", "Circle(out_l)"),
    "other plane": SKETCHED.replace("Plane.XY.offset(wall)", "Plane.XY.__class__(wall)"),
    "extrude keyword": SKETCHED.replace("extrude(amount=total_h)\n", "extrude(amount=total_h, taper=1)\n"),
    "extra statement in part": SKETCHED.replace(LAST, "    print(cx)\nresult = part.part"),
    "call in position": SKETCHED.replace("cx - -15 - cut_margin, cy", "exit() - -15 - cut_margin, cy", 1),
    "name as number": SKETCHED.replace("cx - -15 - cut_margin, cy", "cx - wall - cut_margin, cy", 1),
    "double negation": SKETCHED.replace("cx - -15 - cut_margin, cy", "cx - --15 - cut_margin, cy", 1),
    "string in position": SKETCHED.replace("cx - -15 - cut_margin, cy", "cx - 'a' - cut_margin, cy", 1),
    "infinite position": SKETCHED.replace("-15", "-1e999"),
    "numbers disagree": SKETCHED.replace("(cx - -35 + cut_margin) -", "(cx - -36 + cut_margin) -").replace("cx - -15 - cut_margin, cy", "cx - -14 - cut_margin, cy", 1),
    "inverted cut": SKETCHED.replace("-35", "-5"),
    "cut without mode": SKETCHED.replace(BOX, "align=(Align.MIN, Align.MIN, Align.MIN))"),
    "other mode": SKETCHED.replace("mode=Mode.SUBTRACT)", "mode=Mode.__dict__)"),
    "two boxes in one cut": SKETCHED.replace(BOX + "\n    # BUTTON", BOX + "\n        Box(1, 1, 1)\n    # BUTTON"),
    "cut without margin parameter": PLAIN.replace(LAST, ONE_CUT + LAST),
    "too many cuts": SKETCHED.replace(LAST, ONE_CUT * 8 + LAST),
    "no result": SKETCHED.replace(LAST, ""),
    "trailing statement": SKETCHED + "part\n",
    "attribute result": SKETCHED.replace(LAST, "result = part.part.__class__"),
    "syntax error": SKETCHED + "\n(",
    "deep nesting": SKETCHED + "\nx = " + "-" * 100000 + "1\n",
}


@pytest.mark.parametrize("name", sorted(HOSTILE))
def test_refuses(name):
    assert HOSTILE[name] not in (PLAIN, SKETCHED), "the mutation did not apply"
    with pytest.raises(ScriptRefused):
        validate_case(HOSTILE[name])


# ---------------------------------------------------------------- end to end


def _stl(mesh) -> bytes:
    record = np.zeros(len(mesh.triangles), dtype=[("normal", "<f4", 3), ("corners", "<f4", (3, 3)), ("a", "<u2")])
    record["corners"] = mesh.vertices[mesh.triangles]
    return bytes(80) + struct.pack("<I", len(record)) + record.tobytes()


def _device(script: str, directory: Path) -> tuple[bytes, bytes]:
    """STL and 3MF bytes of the solid that `script` (test data, so trusted) describes."""
    namespace = {}
    exec(script, namespace)
    path = directory / "device.3mf"
    mesher = Mesher()
    mesher.add_shape(namespace["result"], linear_deflection=0.005)
    mesher.write(path)
    return _stl(read_3mf(path.read_bytes())[0]), path.read_bytes()


ASSUMED = {"fit": 0.3, "wall": 1.6, "lip": 0.8, "lip_t": 1.2}


@pytest.fixture
def case_bundle(bundle, tmp_path):
    """The block test bundle with a phone case added to it."""

    def make(script: str = PLAIN, device: str | None = None, sketched: bool = False):
        copy = bundle("block")
        stl, three_mf = _device(device or script, tmp_path)
        copy.add("ir-0001_phone_case_build123d.py", script.encode())
        copy.add("ir-0001_phone_case.stl", stl)
        copy.add("ir-0001_phone_case.3mf", three_mf)
        header = copy.header
        constants = ASSUMED | ({"cut_margin": 1.0} if sketched else {"corner": 8})
        header["assumed"] = [{"name": n, "value": v, "unit": "mm", "meaning": ""} for n, v in constants.items()]
        header["phoneCase"] = {
            "openings": "5 openings placed from a photo sketch (ESTIMATED, not measured)" if sketched
            else "no camera, button or port openings",
            "openingCount": 5 if sketched else 0,
            "cornerRadiusMm": 9.5 if sketched else 8,
            "cornerRadiusClass": "ESTIMATED" if sketched else "ASSUMED",
        }
        copy.write_header(header)
        return copy

    return make


CASE_SUBJECTS = {"case_parameters", "case_brep", "case_device_stl", "case_device_3mf", "case_atelier_3mf"}


@pytest.mark.parametrize("script, sketched", [(PLAIN, False), (SKETCHED, True)], ids=["plain", "sketched"])
def test_the_case_is_built_and_compared(case_bundle, build, script, sketched):
    run = build(case_bundle(script, sketched=sketched), expected=False)
    assert run.code == 0, run.failed()
    report = run.report
    assert CASE_SUBJECTS <= {c["subject"] for c in report["checks"]}
    assert report["outputs"] == ["ir-0001.step", "ir-0001.3mf", "ir-0001_phone_case.step", "ir-0001_phone_case.3mf"]
    step = (run.out / "ir-0001_phone_case.step").read_text()
    assert "fit = 0.3 mm (ASSUMED)" in step
    assert ("no camera, button or port openings" in step) is not sketched
    assert ("corner = 9.5 mm (ESTIMATED from a photo)" in step) is sketched
    names = {c["name"] for c in report["checks"] if c["subject"] == "case_device_stl"}
    assert {"device surface near the script's solid", "script's solid covered by the device surface"} <= names


@pytest.mark.parametrize(
    "script, device, sketched",
    [
        (PLAIN, PLAIN.replace("wall = 1.6 ", "wall = 2.4 "), False),
        (PLAIN, PLAIN.replace("lip = 0.8 ", "lip = 0 "), False),
        (SKETCHED, SKETCHED.replace(ONE_CUT, ""), True),
    ],
    ids=["thicker wall", "no lip", "missing camera hole"],
)
def test_a_different_device_case_fails(case_bundle, build, script, device, sketched):
    assert device != script
    run = build(case_bundle(script, device, sketched), expected=False)
    assert run.code == 1
    assert {subject for subject, _ in run.failed()} == {"case_device_stl", "case_device_3mf"}
    assert run.report["outputs"] == []


def test_a_script_that_disagrees_with_the_header_fails(case_bundle, build):
    run = build(case_bundle(PLAIN.replace("fit = 0.3 ", "fit = 0.5 ")), expected=False)
    assert ("case_parameters", "script matches export.json") in run.failed()


def test_expected_probes_of_the_case(case_bundle, build, tmp_path):
    copy = case_bundle()
    expected = json.loads(copy.expected.read_text())
    expected["case"] = {"solid": [[42, 27, 0.8]], "empty": [[42, 27, 10]]}
    path = tmp_path / "expected.json"
    path.write_text(json.dumps(expected))
    assert build(copy, expected=path).code == 0
    expected["case"]["empty"] = [[42, 27, 0.8]]
    path.write_text(json.dumps(expected))
    run = build(copy, expected=path)
    assert ("case_brep", "expected probes") in run.failed()


def test_expecting_a_case_that_the_bundle_lacks_fails(bundle, build, tmp_path):
    copy = bundle("block")
    expected = json.loads(copy.expected.read_text())
    expected["case"] = {"solid": [[42, 27, 0.8]], "empty": []}
    path = tmp_path / "expected.json"
    path.write_text(json.dumps(expected))
    run = build(copy, expected=path)
    assert run.failed() == {("case_parameters", "the bundle holds a phone case")}


@pytest.mark.parametrize("missing", ["ir-0001_phone_case.stl", "assumed", "phoneCase"])
def test_an_incomplete_case_is_refused(case_bundle, build, missing):
    copy = case_bundle()
    header = copy.header
    if missing.startswith("ir-"):
        header["files"] = [f for f in header["files"] if f["path"] != missing]
    else:
        del header[missing]
    copy.write_header(header)
    run = build(copy, expected=False)
    assert run.code == 2


def _without(copy, *paths: str, **case: str):
    """Unlist `paths` from the bundle and add `case` to its phoneCase entry."""
    header = copy.header
    header["files"] = [f for f in header["files"] if f["path"] not in paths]
    header["phoneCase"] |= case
    copy.write_header(header)
    return copy


def test_a_case_without_a_3mf_is_checked_by_its_stl(case_bundle, build):
    run = build(_without(case_bundle(), "ir-0001_phone_case.3mf"), expected=False)
    assert run.code == 0, run.failed()
    subjects = {c["subject"] for c in run.report["checks"]}
    assert CASE_SUBJECTS - {"case_device_3mf"} <= subjects and "case_device_3mf" not in subjects
    assert "on-device case 3MF: not in the bundle" in run.report["notChecked"]


REASON = "the phone case mesh failed validation and was left out"
MESHES = ("ir-0001_phone_case.stl", "ir-0001_phone_case.3mf")


def test_a_stated_omission_of_the_case_mesh_still_builds_the_script(case_bundle, build):
    run = build(_without(case_bundle(), *MESHES, meshOmitted=REASON), expected=False)
    assert run.code == 0, run.failed()
    subjects = {c["subject"] for c in run.report["checks"]}
    assert {"case_brep", "case_atelier_3mf"} <= subjects
    assert not subjects & {"case_device_stl", "case_device_3mf"}
    assert f"on-device case mesh: {REASON}" in run.report["notChecked"]
    assert "ir-0001_phone_case.step" in run.report["outputs"]


def test_an_omission_that_the_file_list_contradicts_is_refused(case_bundle, build):
    assert build(_without(case_bundle(), meshOmitted=REASON), expected=False).code == 2


@pytest.mark.parametrize("synthetic", [True, False])
def test_a_synthetic_export_is_labelled_in_the_part_and_case_files(case_bundle, build, synthetic):
    copy = case_bundle()
    header = copy.header
    header["synthetic"] = synthetic
    copy.write_header(header)
    run = build(copy, expected=False)
    assert run.code == 0, run.failed()
    assert run.report["synthetic"] is synthetic
    for name in ("ir-0001.step", "ir-0001_phone_case.step"):
        assert ("SYNTHETIC" in (run.out / name).read_text()) is synthetic, name
    for name in ("ir-0001.3mf", "ir-0001_phone_case.3mf"):
        model = zipfile.ZipFile(run.out / name).read("3D/3dmodel.model").decode()
        assert ("SYNTHETIC" in model) is synthetic, name


def test_ray_parity_agrees_with_the_winding_number(tmp_path):
    from atelier.case import ray_parity

    mesh = read_3mf(_device(SKETCHED, tmp_path)[1])[0]
    contains = ray_parity(mesh)
    points = [tuple(p) for p in np.random.default_rng(1).uniform((-1, -1, -1), (86, 56, 31), (300, 3))]
    points += [(42.0, 27.0, z) for z in (-1.0, 0.8, 2.0, 30.0)] + [(0.8, 27.0, 15.0), (2.0, 27.0, 28.6)]
    assert sum(map(contains, points)) > 0
    assert [contains(p) for p in points] == [mesh.contains(p) for p in points]
