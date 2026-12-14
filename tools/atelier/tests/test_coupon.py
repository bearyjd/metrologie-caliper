"""The fit coupon and the fit profile: allow-list, bundle rules and the comparison of the coupon's geometry.

As in test_case, the device meshes here are stand-ins tessellated from a script; CI compares the real on-device meshes
of the bench bundles. data/case/coupon.py is kept equal to the writer's output by a jvmTest of `export`.
"""

from pathlib import Path

import pytest
from build123d import Mesher

from atelier.allowlist import ScriptRefused, validate, validate_case, validate_coupon
from atelier.meshes import MeshError, read_3mf
from conftest import DATA
from test_case import ASSUMED, PLAIN, _device, _stl

COUPON = (DATA / "case" / "coupon.py").read_text()
FITS = [-0.2, 0.1, 0.3]


def test_accepts_the_coupon_and_reads_its_numbers():
    _, values, fits = validate_coupon(COUPON)
    assert values == {"H": 25.4, "wall": 1.6, "lip": 0.8, "lip_t": 1.2, "corner": 8, "straight": 12, "gap": 5, "hole": 2}
    assert fits == FITS


def test_the_three_grammars_do_not_overlap():
    for check in (validate, validate_case):
        with pytest.raises(ScriptRefused):
            check(COUPON)
    with pytest.raises(ScriptRefused):
        validate_coupon(PLAIN)


FIRST_HOLE = "    with Locations((x_1 + s_1 - 2, s_1 - 2, -1)):\n"
HOSTILE = {
    "import os": COUPON + "\nimport os\n",
    "other star import": COUPON.replace("from build123d import *", "from os import *"),
    "call in a number": COUPON.replace("H = 25.4 ", "H = max(1, 2) "),
    "string clearance": COUPON.replace("fit_2 = 0.1 ", "fit_2 = '0.1' "),
    "expression clearance": COUPON.replace("fit_2 = 0.1 ", "fit_2 = 0.1 * 9 "),
    "double negation": COUPON.replace("fit_1 = -0.2 ", "fit_1 = --0.2 "),
    "clearance too small": COUPON.replace("fit_1 = -0.2 ", "fit_1 = -0.6 "),
    "clearance too large": COUPON.replace("fit_3 = 0.3 ", "fit_3 = 2.1 "),
    "clearances out of order": COUPON.replace("fit_2 = 0.1 ", "fit_2 = 0.4 "),
    "no lip": COUPON.replace("lip = 0.8 ", "lip = 0 "),
    "negative wall": COUPON.replace("wall = 1.6 ", "wall = -1.6 "),
    "zero wall": COUPON.replace("wall = 1.6 ", "wall = 0 "),
    "huge thickness": COUPON.replace("H = 25.4 ", "H = 1e9 "),
    "other straight": COUPON.replace("straight = 12 ", "straight = 9999 "),
    "other gap": COUPON.replace("gap = 5 ", "gap = 0.1 "),
    "other hole": COUPON.replace("hole = 2 ", "hole = 200 "),
    "parameter renamed": COUPON.replace("lip_t = 1.2 ", "max = 1.2 "),
    "clearance missing": COUPON.replace("fit_3 = 0.3  # piece 3\n", ""),
    "clearance renumbered": COUPON.replace("fit_3 = 0.3 ", "fit_4 = 0.3 "),
    "changed expression": COUPON.replace("x_2 = x_1 + s_1 + gap", "x_2 = x_1 + s_1 - gap"),
    "dunder in expression": COUPON.replace("x_1 = 0\n", "x_1 = __import__('os')\n"),
    "rebound max": COUPON.replace("x_1 = 0\n", "x_1 = 0\nmax = min\n"),
    "other shape": COUPON.replace("RectangleRounded(2 * s_1, 2 * s_1, corner + fit_1 + wall)", "Circle(s_1)"),
    "other mode": COUPON.replace("mode=Mode.INTERSECT)", "mode=Mode.__dict__)", 1),
    "power": COUPON.replace("extrude(amount=wall + H + 2 * fit_1 + lip_t)", "extrude(amount=wall ** 999999)"),
    "hole moved": COUPON.replace(FIRST_HOLE, FIRST_HOLE.replace("s_1 - 2, -1", "s_1 - 3, -1")),
    "hole removed": COUPON.replace(FIRST_HOLE + "        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n", ""),
    "extra statement": COUPON.replace("result = part.part", "    print(x_1)\nresult = part.part"),
    "trailing statement": COUPON + "part\n",
    "attribute result": COUPON.replace("result = part.part", "result = part.part.__class__"),
    "syntax error": COUPON + "\n(",
    "deep nesting": COUPON + "\nx = " + "-" * 100000 + "1\n",
}


@pytest.mark.parametrize("name", sorted(HOSTILE))
def test_refuses(name):
    assert HOSTILE[name] != COUPON, "the mutation did not apply"
    with pytest.raises(ScriptRefused):
        validate_coupon(HOSTILE[name])


@pytest.mark.parametrize("value, accepted", [("-0.2", True), ("0", True), ("-0.5", True), ("-0.51", False),
                                             ("2", True), ("2.01", False), ("--1", False)])
def test_the_case_takes_a_clearance_in_the_exporters_range(value, accepted):
    script = PLAIN.replace("fit = 0.3 ", f"fit = {value} ")
    if accepted:
        assert validate_case(script)[1]["fit"] == float(value)
    else:
        with pytest.raises(ScriptRefused):
            validate_case(script)


# ---------------------------------------------------------------- end to end


def _coupon_mesh(script: str, directory: Path) -> bytes:
    """STL bytes of the pieces that `script` (test data, so trusted) describes."""
    namespace = {}
    exec(script, namespace)
    path = directory / "coupon.3mf"
    mesher = Mesher()
    mesher.add_shape(namespace["result"], linear_deflection=0.005)
    mesher.write(path)
    return _stl(read_3mf(path.read_bytes(), len(namespace["result"].solids()))[0])


def _record(fits=FITS) -> dict:
    return {"straightMm": 12, "gapMm": 5, "holeDiameterMm": 2,
            "pieces": [{"holes": n, "fitMm": fit} for n, fit in enumerate(fits, start=1)]}


@pytest.fixture
def coupon_bundle(bundle, tmp_path):
    """The block test bundle with a phone case and a fit coupon added to it."""

    def make(device: str = COUPON, record: dict | None = None, fit: float = 0.3, profile: dict | None = None):
        case = PLAIN.replace("fit = 0.3 ", f"fit = {fit:g} ")
        copy = bundle("block")
        stl, three_mf = _device(case, tmp_path)
        copy.add("ir-0001_phone_case_build123d.py", case.encode())
        copy.add("ir-0001_phone_case.stl", stl)
        copy.add("ir-0001_phone_case.3mf", three_mf)
        copy.add("ir-0001_fit_coupon_build123d.py", COUPON.encode())
        copy.add("ir-0001_fit_coupon.stl", _coupon_mesh(device, tmp_path))
        header = copy.header
        constants = ASSUMED | {"fit": fit, "corner": 8}
        header["assumed"] = [{"name": n, "value": v, "unit": "mm", "meaning": ""} for n, v in constants.items()]
        header["phoneCase"] = {"openings": "no camera, button or port openings", "openingCount": 0,
                               "cornerRadiusMm": 8, "cornerRadiusClass": "ASSUMED"}
        header["fitCoupon"] = record or _record()
        if profile is not None:
            header["fitProfile"] = profile
        copy.write_header(header)
        return copy

    return make


COUPON_SUBJECTS = {"coupon_parameters", "coupon_brep", "coupon_device_stl", "coupon_atelier_3mf"}


def test_the_coupon_is_built_and_compared(coupon_bundle, build):
    run = build(coupon_bundle(), expected=False)
    assert run.code == 0, run.failed()
    report = run.report
    assert COUPON_SUBJECTS <= {c["subject"] for c in report["checks"]}
    assert {"ir-0001_fit_coupon.step", "ir-0001_fit_coupon.3mf"} <= set(report["outputs"])
    assert report["fitCoupon"]["pieces"][0] == {"holes": 1, "fitMm": -0.2}
    step = (run.out / "ir-0001_fit_coupon.step").read_text()
    assert "choices, not recommendations" in step and "-0.2 mm per side" in step
    mesh, manifold = read_3mf((run.out / "ir-0001_fit_coupon.3mf").read_bytes(), 3)
    assert manifold and mesh.shells() == 3


@pytest.mark.parametrize(
    "device",
    [
        COUPON.replace("fit_2 = 0.1 ", "fit_2 = 0.2 "),
        COUPON.replace("wall = 1.6 ", "wall = 2.4 "),
        COUPON.replace(FIRST_HOLE, FIRST_HOLE.replace("s_1 - 2, -1", "s_1 - 6, -1")),
    ],
    ids=["a clearance 0.1 mm off", "thicker wall", "hole moved"],
)
def test_a_different_device_coupon_fails(coupon_bundle, build, device):
    assert device != COUPON
    run = build(coupon_bundle(device), expected=False)
    assert run.code == 1
    assert {subject for subject, _ in run.failed()} == {"coupon_device_stl"}
    assert run.report["outputs"] == []


def test_a_record_that_disagrees_with_the_script_fails(coupon_bundle, build):
    run = build(coupon_bundle(record=_record([-0.2, 0.15, 0.3])), expected=False)
    assert ("coupon_parameters", "script matches export.json") in run.failed()


def test_expecting_a_coupon_that_the_bundle_lacks_fails(bundle, build, tmp_path):
    import json

    copy = bundle("block")
    expected = json.loads(copy.expected.read_text())
    expected["coupon"] = {"solid": [[1, 1, 1]], "empty": []}
    path = tmp_path / "expected.json"
    path.write_text(json.dumps(expected))
    assert build(copy, expected=path).failed() == {("coupon_parameters", "the bundle holds a fit coupon")}


def _break(header: dict, how: str) -> None:
    files = header["files"]
    record = header.get("fitCoupon")
    if how == "no record":
        del header["fitCoupon"]
    elif how == "record says omitted":
        header["fitCoupon"] = {"omitted": "none"}
    elif how == "no script":
        header["files"] = [f for f in files if f["path"] != "ir-0001_fit_coupon_build123d.py"]
    elif how == "no mesh":
        header["files"] = [f for f in files if f["path"] != "ir-0001_fit_coupon.stl"]
    elif how == "mesh both omitted and listed":
        record["meshOmitted"] = "it failed"
    elif how == "pieces misnumbered":
        record["pieces"][1]["holes"] = 5
    elif how == "clearance not a number":
        record["pieces"][0]["fitMm"] = "0.1"
    elif how == "no size":
        del record["gapMm"]


@pytest.mark.parametrize("how", ["no record", "record says omitted", "no script", "no mesh",
                                 "mesh both omitted and listed", "pieces misnumbered", "clearance not a number", "no size"])
def test_an_inconsistent_coupon_is_refused(coupon_bundle, build, how):
    copy = coupon_bundle()
    header = copy.header
    _break(header, how)
    copy.write_header(header)
    assert build(copy, expected=False).code == 2


def test_a_stated_omission_of_the_coupon_mesh_still_builds_the_script(coupon_bundle, build):
    copy = coupon_bundle()
    header = copy.header
    header["files"] = [f for f in header["files"] if f["path"] != "ir-0001_fit_coupon.stl"]
    header["fitCoupon"]["meshOmitted"] = "it failed validation"
    copy.write_header(header)
    run = build(copy, expected=False)
    assert run.code == 0, run.failed()
    assert "on-device fit coupon mesh: it failed validation" in run.report["notChecked"]
    assert "ir-0001_fit_coupon.step" in run.report["outputs"]


PROFILE = {"printer": "printer 'x'", "material": "material y", "fitMm": -0.2, "wallMm": 1.6, "lipMm": 0.8}


def test_a_fit_profile_is_carried_into_the_report_and_case_files(coupon_bundle, build):
    run = build(coupon_bundle(fit=-0.2, profile=PROFILE), expected=False)
    assert run.code == 0, run.failed()
    assert run.report["fitProfile"] == PROFILE
    step = (run.out / "ir-0001_phone_case.step").read_text()
    assert "material y" in step and "fit = -0.2 mm (ASSUMED)" in step


@pytest.mark.parametrize("change", [{"fitMm": 0.1}, {"wallMm": 2}, {"lipMm": 0}, {"printer": 3}, {"material": None}])
def test_a_profile_that_disagrees_with_the_constants_is_refused(coupon_bundle, build, change):
    assert build(coupon_bundle(fit=-0.2, profile=PROFILE | change), expected=False).code == 2


def test_a_3mf_with_another_number_of_objects_is_refused(tmp_path):
    with pytest.raises(MeshError):
        read_3mf(_device(PLAIN, tmp_path)[1], 2)
