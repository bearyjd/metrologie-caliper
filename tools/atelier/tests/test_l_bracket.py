"""The L-bracket (`l_bracket`): geometry rules, the script allow-list, surfaces and builds."""

import struct

import numpy as np
import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.checks import Checks
from atelier.geometry import as_scripted, part_for
from atelier.meshes import Mesh, read_stl
from atelier.surfaces import (
    bracket_corners_missing,
    triangles_into_the_notch,
    triangles_off_the_part,
    vertices_off_the_bracket,
)
from atelier.verify import Verifier
from conftest import DATA

L_BRACKET = "l_bracket"
BRACKET = {"A": 52.4, "B": 37.9, "Wd": 24.6, "t1": 3.2, "t2": 4.1}
THIN = {"A": 8.001, "B": 6.001, "Wd": 5.0, "t1": 0.001, "t2": 8.0}
SCRIPT = (DATA / "bracket" / "ir-0001_build123d.py").read_text()


def test_volume_area_box_and_assumed_shape():
    part = part_for(L_BRACKET, BRACKET)
    outline = 52.4 * 3.2 + (37.9 - 3.2) * 4.1
    assert part.volume == pytest.approx(outline * 24.6)
    assert part.area == pytest.approx(2 * outline + 2 * (52.4 + 37.9) * 24.6)
    assert part.lower == (0, 0, 0) and part.upper == (52.4, 37.9, 24.6)
    assert part.legs == (3.2, 4.1) and part.radius is None
    assert part.assumed == [
        "legs flat, square to each other in sharp corners, both Wd wide, no fillet, chamfer, gusset or hole (not measured)"
    ]


@pytest.mark.parametrize("parameters", [
    {k: v for k, v in BRACKET.items() if k != "t2"}, BRACKET | {"d": 4.0}, BRACKET | {"inner_A": 48.3},
])
def test_a_parameter_set_of_another_shape_is_refused(parameters):
    with pytest.raises(ValueError, match="cannot have"):
        part_for(L_BRACKET, parameters)


@pytest.mark.parametrize("change, message", [
    ({"t1": 0.0009}, "below the design limit"), ({"t2": 0.0009}, "below the design limit"),
    ({"Wd": 0.0009}, "below the design limit"), ({"t2": 52.4}, "leg 1 does not reach past leg 2"),
    ({"t1": 37.8995}, "leg 2 does not reach past leg 1"), ({"A": 10000.001}, "above the design maximum"),
    ({"A": 1e308, "B": 1e308}, "above the design maximum"), ({"A": 9000.0, "t1": 0.001}, "single-precision"),
])
def test_impossible_sizes_are_refused(change, message):
    with pytest.raises(ValueError, match=message):
        part_for(L_BRACKET, BRACKET | change)


@pytest.mark.parametrize("change", [{"t1": 0.001}, {"A": 9000.0}, {"A": 2000.0, "t1": 0.001}])
def test_sizes_on_the_limits_are_accepted(change):
    part_for(L_BRACKET, BRACKET | change)


def test_the_precision_guard_rounds_the_size_as_the_exporter_does():
    # Single precision holds 2047.99997 as 2048, where its spacing is twice that just below.
    with pytest.raises(ValueError, match="single-precision"):
        part_for(L_BRACKET, BRACKET | {"A": 2047.99997, "t1": 0.001})


def _solid(v, x, y, z):
    leg_1 = 0 < x < v["A"] and 0 < y < v["t1"]
    leg_2 = 0 < x < v["t2"] and 0 < y < v["B"]
    return (leg_1 or leg_2) and 0 < z < v["Wd"]


@pytest.mark.parametrize("values", [
    BRACKET, THIN, BRACKET | {"t2": 52.399}, BRACKET | {"Wd": 0.001},
], ids=["plain", "thin", "stub", "sheet"])
def test_probes_stay_on_their_side_of_every_surface(values):
    part = part_for(L_BRACKET, values)
    assert all(_solid(values, *p) for p in part.solid), [p for p in part.solid if not _solid(values, *p)]
    assert not any(_solid(values, *p) for p in part.empty), [p for p in part.empty if _solid(values, *p)]


def test_there_are_probes_across_every_face():
    part = part_for(L_BRACKET, BRACKET)
    faces = [
        ((26.2, 0, 12.3), (0, -1, 0)), ((52.4, 1.6, 12.3), (1, 0, 0)), ((28.25, 3.2, 12.3), (0, 1, 0)),
        ((4.1, 20.55, 12.3), (1, 0, 0)), ((2.05, 37.9, 12.3), (0, 1, 0)), ((0, 18.95, 12.3), (-1, 0, 0)),
    ]
    for leg in ((28.25, 1.6), (2.05, 20.55)):
        faces += [((*leg, 0), (0, 0, -1)), ((*leg, 24.6), (0, 0, 1))]
    for point, outward in faces:
        for target, side in ((part.solid, -0.02), (part.empty, 0.02)):
            wanted = tuple(p + side * n for p, n in zip(point, outward))
            assert any(probe == pytest.approx(wanted) for probe in target), (point, side)


def _off(part, points):
    return triangles_off_the_part(part, np.array(points, dtype=float), np.array([[0, 1, 2]]), 0.01)


def test_only_the_faces_of_the_bracket_count():
    part = part_for(L_BRACKET, BRACKET)
    assert _off(part, [(0, 0, 0), (52.4, 0, 0), (52.4, 0, 24.6)]) == 0
    assert _off(part, [(52.4, 3.2, 0), (4.1, 3.2, 0), (4.1, 3.2, 24.6)]) == 0
    assert _off(part, [(4.1, 3.2, 0), (4.1, 37.9, 0), (4.1, 37.9, 24.6)]) == 0
    assert _off(part, [(0, 0, 24.6), (52.4, 0, 24.6), (52.4, 3.2, 24.6)]) == 0
    # The inner face of leg 1 carried on into the corner, and the slope that would replace the corner.
    assert _off(part, [(0, 3.2, 0), (4.1, 3.2, 0), (4.1, 3.2, 24.6)]) == 1
    assert _off(part, [(52.4, 3.2, 0), (4.1, 37.9, 0), (4.1, 37.9, 24.6)]) == 1


def test_a_cap_triangle_across_the_notch_is_found_where_thick_legs_hide_it():
    """With legs this thick every corner, midpoint and the centre of the triangle are on the cap."""
    values = {"A": 10.0, "B": 10.0, "Wd": 5.0, "t1": 6.0, "t2": 6.0}
    part = part_for(L_BRACKET, values)
    vertices = np.array([(10, 0, 0), (6, 10, 0), (0, 0, 0)], dtype=float)
    triangle = np.array([[0, 1, 2]])
    assert triangles_off_the_part(part, vertices, triangle, 0.01) == 0
    assert triangles_into_the_notch(part, vertices, triangle, 0.01) == 1


def _device(name):
    return read_stl((DATA / name / "ir-0001.stl").read_bytes())


@pytest.mark.parametrize("name, values", [("bracket", BRACKET), ("bracket_thin", THIN)])
def test_the_exporters_mesh_has_the_twelve_corners_and_nothing_else(name, values):
    mesh, part = _device(name), part_for(L_BRACKET, values)
    assert len(mesh.vertices) == 12
    assert vertices_off_the_bracket(part, mesh.vertices, mesh.triangles, 0.01) == 0
    assert bracket_corners_missing(part, mesh.vertices, mesh.triangles, 0.01) == 0
    assert triangles_into_the_notch(part, mesh.vertices, mesh.triangles, 0.01) == 0


def _failed(part, mesh):
    checks = Checks()
    Verifier(checks, part, None).mesh("device_stl", mesh, mesh.is_manifold_and_oriented())
    return [r["name"] for r in checks.results if not r["passed"]]


def test_a_thin_leg_taken_away_is_found():
    """Leg 1 cut back to leg 2 moves every corner of its end by 0.001 mm, under the face tolerance."""
    mesh, part = _device("bracket_thin"), part_for(L_BRACKET, THIN)
    vertices = mesh.vertices.copy()
    end = np.abs(vertices[:, 0] - 8.001) < 1e-5
    assert end.sum() == 4
    vertices[end, 0] = 8.0
    failed = _failed(part, Mesh(vertices, mesh.triangles))
    assert "vertices on the corners" in failed and "every corner" in failed


@pytest.mark.parametrize("move", [(0.0, 0.05, 0.0), (0.05, 0.0, 0.0), (0.0, 0.0, -0.05)], ids=["y", "x", "z"])
def test_a_corner_moved_is_found(move):
    mesh, part = _device("bracket"), part_for(L_BRACKET, BRACKET)
    vertices = mesh.vertices.copy()
    inner = np.abs(vertices - (4.1, 3.2, 24.6)).max(axis=1) < 1e-4
    assert inner.sum() == 1
    vertices[inner] += move
    assert "vertices on the corners" in _failed(part, Mesh(vertices, mesh.triangles))


def test_a_mesh_with_the_legs_exchanged_fails():
    mesh = _device("bracket")
    swapped = part_for(L_BRACKET, BRACKET | {"t1": 4.1, "t2": 3.2})
    assert "surface on the template" in _failed(swapped, mesh)


def test_the_expected_amounts_follow_the_scripts_own_values():
    exact = BRACKET | {"t1": 0.0010004}
    scripted = as_scripted(part_for(L_BRACKET, exact), exact | {"t1": 0.001})
    rounded = part_for(L_BRACKET, BRACKET | {"t1": 0.001})
    assert scripted.volume == pytest.approx(rounded.volume, rel=1e-12)
    assert scripted.area == pytest.approx(rounded.area, rel=1e-12)


def test_the_scripts_of_the_exporter_are_allowed():
    assert validate(SCRIPT)[1] == BRACKET
    assert validate((DATA / "bracket_thin" / "ir-0001_build123d.py").read_text())[1] == THIN


def test_a_reach_on_the_limit_survives_the_rounding_of_the_script():
    # The exporter accepts A = 3.001000498 with t2 = 3.000000502 and writes both at six decimals.
    script = SCRIPT.replace("A = 52.4", "A = 3.001").replace("t2 = 4.1  #", "t2 = 3.000001  #")
    assert script.count("3.001") == 1 and script.count("3.000001") == 1
    assert validate(script)[1]["t2"] == 3.000001


OUTLINE = "Polygon((0, 0), (A, 0), (A, t1), (t2, t1), (t2, B), (0, B), align=(Align.NONE, Align.NONE))"
EXTRUDE = "extrude(amount=Wd)"
HOSTILE = {
    "import": SCRIPT + "\nimport os\n",
    "open": SCRIPT.replace("result = part.part", "open('/etc/passwd')\nresult = part.part"),
    "call in a point": SCRIPT.replace("(A, t1)", "(A, exit())"),
    "builtin in a point": SCRIPT.replace("(A, t1)", "(A, open)"),
    "arithmetic in a point": SCRIPT.replace("(A, t1)", "(A, t1 ** 99)"),
    "another point": SCRIPT.replace("(A, t1)", "(A, t2)"),
    "point dropped": SCRIPT.replace("(t2, t1), ", ""),
    "point added": SCRIPT.replace("(0, B), align", "(0, B), (-1, B), align"),
    "points unpacked": SCRIPT.replace("(0, B), align", "(0, B), *[(0, 0)] * 1000000000, align"),
    "centred": SCRIPT.replace("Align.NONE, Align.NONE", "Align.CENTER, Align.CENTER"),
    "not aligned at all": SCRIPT.replace(", align=(Align.NONE, Align.NONE)", ""),
    "subtracted": SCRIPT.replace("Align.NONE))", "Align.NONE), mode=Mode.SUBTRACT)"),
    "extruded by another": SCRIPT.replace(EXTRUDE, "extrude(amount=A)"),
    "extruded by a number": SCRIPT.replace(EXTRUDE, "extrude(amount=10 ** 100)"),
    "extruded both ways": SCRIPT.replace(EXTRUDE, "extrude(amount=Wd, both=True)"),
    "not extruded": SCRIPT.replace("    " + EXTRUDE, ""),
    "extruded twice": SCRIPT.replace("    " + EXTRUDE, f"    {EXTRUDE}\n    {EXTRUDE}"),
    "another plane": SCRIPT.replace("BuildSketch()", "BuildSketch(Plane.XZ)"),
    "two contexts": SCRIPT.replace("BuildSketch():", "BuildSketch(), open('x'):"),
    "extra statement": SCRIPT.replace(OUTLINE, OUTLINE + "\n        exit()"),
    "attribute": SCRIPT.replace("result = part.part", "result = part.part.__class__"),
    "unknown name": SCRIPT.replace("Wd = 24.6", "Wd = 24.6\nz = 1"),
    "name of another shape": SCRIPT.replace("Wd = 24.6", "Wd = 24.6\nDi = 1"),
    "name twice": SCRIPT.replace("Wd = 24.6", "Wd = 24.6\nWd = 24.6"),
    "value is a call": SCRIPT.replace("t1 = 3.2", "t1 = __import__('os')"),
    "value is huge": SCRIPT.replace("t1 = 3.2", "t1 = 10 ** 100"),
    "value too large": SCRIPT.replace("A = 52.4", "A = 1" + "0" * 400),
    "value under the limit": SCRIPT.replace("t1 = 3.2", "t1 = 5e-324"),
    "value missing": SCRIPT.replace("t2 = 4.1  #", "#"),
    "leg 1 short of leg 2": SCRIPT.replace("t2 = 4.1", "t2 = 52.4"),
    "leg 2 short of leg 1": SCRIPT.replace("t1 = 3.2", "t1 = 37.8995"),
    "self-intersecting": SCRIPT.replace("t1 = 3.2", "t1 = 99"),
    "too many statements": SCRIPT.replace("result = part.part", "result = part.part\n" * 80),
}


@pytest.mark.parametrize("script", HOSTILE.values(), ids=HOSTILE.keys())
def test_anything_else_is_refused(script):
    assert script != SCRIPT
    with pytest.raises(ScriptRefused):
        validate(script)


@pytest.mark.parametrize("name", ["bracket", "bracket_thin"])
def test_the_bundle_of_the_exporter_passes(bundle, build, name):
    run = build(bundle(name))
    assert run.code == 0, run.failed()
    assert run.report["passed"] and run.report["outputs"] == ["ir-0001.step", "ir-0001.3mf"]


def test_a_script_that_disagrees_with_export_json_fails(bundle, build):
    copy = bundle("bracket")
    copy.script = copy.script.replace("t1 = 3.2", "t1 = 3.3")
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("parameters", "script matches export.json") in run.failed()


def test_a_device_mesh_with_a_longer_leg_fails(bundle, build):
    copy = bundle("bracket")
    stl = bytearray(copy.read("ir-0001.stl"))
    moved = 0
    for triangle in range(int.from_bytes(stl[80:84], "little")):
        for corner in range(3):
            at = 84 + 50 * triangle + 12 + 12 * corner
            if abs(struct.unpack_from("<f", stl, at)[0] - 52.4) < 1e-3:
                struct.pack_into("<f", stl, at, 52.45)
                moved += 1
    assert moved
    copy.write("ir-0001.stl", bytes(stl))
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("device_stl", "surface on the template") in run.failed()
