"""The stepped shaft (`stepped_shaft_<n>`): geometry rules, the script allow-list, surfaces and builds."""

import math
import struct

import numpy as np
import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.checks import Checks
from atelier.geometry import as_scripted, part_for
from atelier.meshes import Mesh, read_stl
from atelier.surfaces import step_corners_missing, triangles_off_the_part, vertices_off_the_steps
from atelier.verify import Verifier
from conftest import DATA

THREE = "stepped_shaft_3"
SHAFT = {"D_1": 18.6, "l_1": 14.3, "D_2": 27.4, "l_2": 9.7, "D_3": 12.2, "l_3": 21.6}
THIN = {f"D_{k}": 12.0 if k % 2 else 11.998 for k in range(1, 9)} | {
    f"l_{k}": 2.5 if k in (1, 8) else 0.001 for k in range(1, 9)
}
SCRIPT = (DATA / "shaft" / "ir-0001_build123d.py").read_text()


def test_volume_area_box_and_assumed_shape():
    part = part_for(THREE, SHAFT)
    assert part.volume == pytest.approx(math.pi * (9.3**2 * 14.3 + 13.7**2 * 9.7 + 6.1**2 * 21.6))
    walls = 2 * math.pi * (9.3 * 14.3 + 13.7 * 9.7 + 6.1 * 21.6)
    faces = math.pi * (9.3**2 + 6.1**2 + (13.7**2 - 9.3**2) + (13.7**2 - 6.1**2))
    assert part.area == pytest.approx(walls + faces)
    assert part.lower == (-13.7, -13.7, 0) and part.upper == (13.7, 13.7, pytest.approx(45.6))
    assert part.radius == 13.7
    assert part.assumed == ["steps round and coaxial with flat square shoulders, no chamfer, fillet or groove (not measured)"]


@pytest.mark.parametrize("template, parameters", [
    (THREE, {k: v for k, v in SHAFT.items() if k != "l_2"}),
    (THREE, SHAFT | {"D_4": 4.0}),
    ("stepped_shaft_2", SHAFT),
])
def test_a_parameter_set_of_another_shape_is_refused(template, parameters):
    with pytest.raises(ValueError, match="cannot have"):
        part_for(template, parameters)


@pytest.mark.parametrize("template", ["stepped_shaft", "stepped_shaft_1", "stepped_shaft_9", "stepped_shaft_03"])
def test_a_step_count_the_template_does_not_have_is_refused(template):
    with pytest.raises(ValueError, match="unsupported template"):
        part_for(template, SHAFT)


@pytest.mark.parametrize("change, message", [
    ({"D_2": 18.6}, "shoulder"), ({"D_2": 18.6015}, "shoulder"),
    ({"l_2": 0.0009}, "shorter than the design limit"), ({"D_3": 0.0009}, "narrower than the design limit"),
    ({"l_1": 9000.0, "l_2": 0.001}, "single-precision"),
])
def test_impossible_sizes_are_refused(change, message):
    with pytest.raises(ValueError, match=message):
        part_for(THREE, SHAFT | change)


@pytest.mark.parametrize("change", [{"D_2": 18.602}, {"D_3": 18.6}, {"l_2": 0.001}, {"l_1": 9000.0}])
def test_sizes_on_the_limits_are_accepted(change):
    part_for(THREE, SHAFT | change)


def _solid(values, x, y, z):
    steps = len(values) // 2
    bottom = 0.0
    for k in range(1, steps + 1):
        top = bottom + values[f"l_{k}"]
        if bottom < z < top:
            return math.hypot(x, y) < values[f"D_{k}"] / 2
        bottom = top
    return False


@pytest.mark.parametrize("values", [
    SHAFT, THIN, SHAFT | {"D_2": 18.602}, SHAFT | {"l_2": 0.001}, SHAFT | {"D_1": 0.001}, SHAFT | {"D_3": 0.05},
], ids=["plain", "thin", "thin shoulder", "short step", "hair", "pin"])
def test_probes_stay_on_their_side_of_every_surface(values):
    part = part_for(f"stepped_shaft_{len(values) // 2}", values)
    assert all(_solid(values, *p) for p in part.solid), [p for p in part.solid if not _solid(values, *p)]
    assert not any(_solid(values, *p) for p in part.empty), [p for p in part.empty if _solid(values, *p)]


def test_there_are_probes_on_both_sides_of_every_wall_and_shoulder():
    part = part_for(THREE, SHAFT)
    for radius, z in ((9.3, 7.15), (13.7, 19.15), (6.1, 34.8)):
        for target, offset in ((part.solid, -0.02), (part.empty, 0.02)):
            assert any(p == pytest.approx((radius + offset, 0, z)) for p in target), (radius, offset)
    for radius, z, below in ((11.5, 14.3, False), (9.9, 24.0, True)):
        over, under = (part.empty, part.solid) if below else (part.solid, part.empty)
        assert any(p == pytest.approx((radius, 0, z + 0.02)) for p in over)
        assert any(p == pytest.approx((radius, 0, z - 0.02)) for p in under)


def _off(part, points):
    return triangles_off_the_part(part, np.array(points, dtype=float), np.array([[0, 1, 2]]), 0.01)


def test_only_the_faces_of_the_shaft_count():
    part = part_for(THREE, SHAFT)
    ring = lambda r, a, z: [r * math.cos(a), r * math.sin(a), z]
    assert _off(part, [ring(9.3, 0, 0), ring(9.3, 0.05, 0), ring(9.3, 0, 14.3)]) == 0
    assert _off(part, [ring(9.3, 0, 14.3), ring(13.7, 0, 14.3), ring(13.7, 0.05, 14.3)]) == 0
    assert _off(part, [ring(6.1, 0, 45.6), ring(6.1, 2, 45.6), [0, 0, 45.6]]) == 0
    # The wall of step 1 carried into step 2, and a lid across step 2.
    assert _off(part, [ring(9.3, 0, 14.3), ring(9.3, 0.05, 14.3), ring(9.3, 0, 20)]) == 1
    assert _off(part, [ring(9.3, 0, 20), ring(13.7, 0, 20), ring(13.7, 0.05, 20)]) == 1


def _device(name):
    return read_stl((DATA / name / "ir-0001.stl").read_bytes())


@pytest.mark.parametrize("name, values", [("shaft", SHAFT), ("shaft_thin", THIN)])
def test_every_vertex_of_the_exporters_mesh_is_on_a_corner_circle(name, values):
    mesh = _device(name)
    part = part_for(f"stepped_shaft_{len(values) // 2}", values)
    assert vertices_off_the_steps(part, mesh.vertices, mesh.triangles, 0.01) == 0
    assert step_corners_missing(part, mesh.vertices, mesh.triangles, 0.01) == 0


def test_a_shoulder_left_out_of_a_thin_shaft_is_found():
    mesh = _device("shaft_thin")
    part = part_for("stepped_shaft_8", THIN)
    vertices = mesh.vertices.copy()
    # Step 2 taken to the diameter of its neighbours: off by less than the face tolerance.
    z = vertices[:, 2]
    rho = np.hypot(vertices[:, 0], vertices[:, 1])
    narrow = (np.abs(rho - 5.999) < 1e-4) & (np.abs(z - 2.5) < 2e-4)
    assert narrow.any()
    vertices[narrow, :2] *= 6.0 / 5.999
    assert triangles_off_the_part(part, vertices, mesh.triangles, 0.01) == 0
    assert step_corners_missing(part, vertices, mesh.triangles, 0.01) > 0


def test_the_verifier_refuses_a_turned_ring_on_a_thin_shoulder():
    """A ring turned against its neighbours keeps every vertex on its circle but crosses the thin shoulder."""
    mesh = _device("shaft_thin")
    part = part_for("stepped_shaft_8", THIN)
    vertices = mesh.vertices.copy()
    ring = np.abs(np.hypot(vertices[:, 0], vertices[:, 1]) - 6.0) < 1e-4
    top = ring & (np.abs(vertices[:, 2] - 2.5) < 2e-4)
    angle = math.pi / int(top.sum())
    turn = np.array([[math.cos(angle), -math.sin(angle)], [math.sin(angle), math.cos(angle)]])
    vertices[top, :2] = vertices[top, :2] @ turn.T
    checks = Checks()
    Verifier(checks, part, None).mesh("device_stl", Mesh(vertices, mesh.triangles), True)
    assert ["walls apart"] == [
        r["name"] for r in checks.results if not r["passed"] and r["name"] in ("walls apart", "vertices on the corner circles")
    ]


def test_a_second_shell_on_the_corner_circles_is_refused():
    """A closed sliver shell on the corner circles of a wall passes every check of where the surface lies."""
    mesh = _device("shaft")
    part = part_for(THREE, SHAFT)
    corners = [[9.3 * math.cos(a), 9.3 * math.sin(a), z] for z in (0.0, 14.3) for a in (0.001, 0.002)]
    shell = np.array([[0, 1, 2], [1, 3, 2], [0, 2, 3], [0, 3, 1]]) + len(mesh.vertices)
    tampered = Mesh(np.vstack([mesh.vertices, corners]), np.vstack([mesh.triangles, shell]))
    assert tampered.is_manifold_and_oriented()
    checks = Checks()
    Verifier(checks, part, None).mesh("device_stl", tampered, True)
    assert [r["name"] for r in checks.results if not r["passed"]] == ["one connected surface"]


@pytest.mark.parametrize("name", ["shaft", "shaft_thin"])
def test_the_exporters_mesh_is_one_shell(name):
    assert _device(name).is_one_shell()


@pytest.mark.parametrize("values", [
    {"D_1": 1e308, "D_2": 5e307, "l_1": 1e308, "l_2": 1e308},
    {"D_1": 18.6, "D_2": 27.4, "l_1": 10000.001, "l_2": 9.7},
    {"D_1": 10000.001, "D_2": 27.4, "l_1": 14.3, "l_2": 9.7},
])
def test_a_size_above_the_design_maximum_is_refused(values):
    with pytest.raises(ValueError, match="above the design maximum"):
        part_for("stepped_shaft_2", values)


@pytest.mark.parametrize("value", [1e308, 10**400], ids=["float", "integer"])
def test_a_hostile_number_in_export_json_is_refused_not_a_crash(bundle, build, value):
    copy = bundle("shaft")
    header = copy.header
    for parameter in header["model"]["parameters"]:
        if parameter["name"] in ("l_1", "l_2"):
            parameter["valueMm"] = value
    copy.write_header(header)
    assert build(copy, expected=False).code == 2


def _flip(triangles, first, second):
    """Swap the diagonal of the quadrilateral two neighbouring triangles form."""
    a, b = (list(triangles[i]) for i in (first, second))
    k = next(k for k in range(3) if a[k] in b and a[(k + 1) % 3] in b)
    u, v, p = a[k], a[(k + 1) % 3], a[(k + 2) % 3]
    q = next(corner for corner in b if corner not in (u, v))
    out = triangles.copy()
    out[first], out[second] = [u, q, p], [q, v, p]
    return out


def test_a_bevel_in_place_of_part_of_a_thin_shoulder_is_refused():
    """Flipping one edge between a shoulder and a wall keeps every vertex, and moves the surface by under 0.01 mm."""
    mesh = _device("shaft_thin")
    part = part_for("stepped_shaft_8", THIN)
    rho = np.hypot(mesh.vertices[:, 0], mesh.vertices[:, 1])[mesh.triangles]
    z = mesh.vertices[:, 2][mesh.triangles]
    narrow = np.abs(rho - 5.999) < 1e-4
    # The first shoulder, z = 2.5, and the wall of step 2 above it.
    level = np.all(np.abs(z - 2.5) < 2e-4, axis=1) & (narrow.sum(axis=1) == 2)
    wall = narrow.all(axis=1) & (np.abs(z - 2.5) < 2e-4).any(axis=1) & (z.max(axis=1) < 2.502)
    first, second = next(
        (i, j) for i in np.flatnonzero(level) for j in np.flatnonzero(wall)
        if len(set(mesh.triangles[i]) & set(mesh.triangles[j])) == 2
    )
    checks = Checks()
    Verifier(checks, part, None).mesh("device_stl", Mesh(mesh.vertices, _flip(mesh.triangles, first, second)), True)
    assert [r["name"] for r in checks.results if not r["passed"]] == ["every triangle on one face"]


@pytest.mark.parametrize("digits", ["1" + "0" * 400, "1e400"])
def test_an_oversized_number_in_the_script_is_refused(digits):
    with pytest.raises(ScriptRefused):
        validate(SCRIPT.replace("D_1 = 18.6", f"D_1 = {digits}"))


def _device_mesh(values, segments):
    """A shaft as the exporter tessellates it, one polygon for every ring, in the single precision of a binary STL."""
    steps = len(values) // 2
    rings, z = [(0.0, 0.0)], 0.0
    for k in range(1, steps + 1):
        rings.append((values[f"D_{k}"] / 2, z))
        z += values[f"l_{k}"]
        rings.append((values[f"D_{k}"] / 2, z))
    rings.append((0.0, z))
    angles = 2 * math.pi * np.arange(segments) / segments
    vertices = np.array([[r * math.cos(a), r * math.sin(a), height] for r, height in rings for a in angles])
    vertices = vertices.astype(np.float32).astype(float)
    triangles = []
    for ring in range(len(rings) - 1):
        for i in range(segments):
            a, b = ring * segments + i, ring * segments + (i + 1) % segments
            c, d = a + segments, b + segments
            # The rings on the axis are one point each, so one of the two triangles there is empty.
            if ring:
                triangles.append([a, b, d if ring < len(rings) - 2 else c])
            if ring < len(rings) - 2:
                triangles.append([a, d, c] if ring else [a, d, c])
    used, indices = np.unique(vertices, axis=0, return_inverse=True)
    return Mesh(used, indices.reshape(-1)[np.array(triangles)])


def test_single_precision_rounding_of_a_thin_step_far_from_the_origin_is_not_a_fault():
    """The exporter accepts this shaft: its STL holds the 0.001 mm step, but some 2 % shorter."""
    values = {"D_1": 0.1, "l_1": 2000.0, "D_2": 200.0, "l_2": 0.001}
    mesh = _device_mesh(values, 316)
    checks = Checks()
    Verifier(checks, part_for("stepped_shaft_2", values), None).mesh("device_stl", mesh, mesh.is_manifold_and_oriented())
    assert [r for r in checks.results if not r["passed"]] == []


def test_a_script_size_under_the_design_limit_is_refused():
    with pytest.raises(ScriptRefused):
        validate(SCRIPT.replace("D_1 = 18.6", "D_1 = 5e-324"))


def test_the_expected_amounts_follow_the_scripts_own_values():
    exact = SHAFT | {"l_2": 0.4000004}
    scripted = as_scripted(part_for(THREE, exact), exact | {"l_2": 0.4})
    rounded = part_for(THREE, SHAFT | {"l_2": 0.4})
    assert scripted.volume == pytest.approx(rounded.volume, rel=1e-12)
    assert scripted.area == pytest.approx(rounded.area, rel=1e-12)


def test_the_scripts_of_the_exporter_are_allowed():
    assert validate(SCRIPT)[1] == SHAFT
    assert validate((DATA / "shaft_thin" / "ir-0001_build123d.py").read_text())[1] == THIN


ALIGN = "align=(Align.CENTER, Align.CENTER, Align.MIN)"
FIRST = f"    Cylinder(D_1 / 2, l_1, {ALIGN})\n"
SECOND = f"    with Locations((0, 0, l_1)):\n        Cylinder(D_2 / 2, l_2, {ALIGN})\n"
THIRD = f"    with Locations((0, 0, l_1 + l_2)):\n        Cylinder(D_3 / 2, l_3, {ALIGN})\n"
HOSTILE = {
    "import": SCRIPT + "\nimport os\n",
    "open": SCRIPT.replace("result = part.part", "open('/etc/passwd')\nresult = part.part"),
    "call in a position": SCRIPT.replace("(0, 0, l_1)", "(0, 0, exit())"),
    "builtin in a position": SCRIPT.replace("(0, 0, l_1)", "(0, 0, open)"),
    "position elsewhere": SCRIPT.replace("(0, 0, l_1)", "(1, 0, l_1)"),
    "position of another step": SCRIPT.replace("(0, 0, l_1)", "(0, 0, l_2)"),
    "power": SCRIPT.replace("D_1 / 2", "D_1 ** 2"),
    "diameters swapped": SCRIPT.replace("D_1 / 2", "D_3 / 2"),
    "repetition": SCRIPT.replace("D_1 / 2", "[0] * 1000000000"),
    "subtracted": SCRIPT.replace(THIRD, THIRD.replace(ALIGN, f"{ALIGN}, mode=Mode.SUBTRACT")),
    "step dropped": SCRIPT.replace(SECOND, ""),
    "step twice": SCRIPT.replace(SECOND, SECOND * 2),
    "steps reordered": SCRIPT.replace(SECOND + THIRD, THIRD + SECOND),
    "two contexts": SCRIPT.replace("(0, 0, l_1)):", "(0, 0, l_1)), open('x'):"),
    "extra statement": SCRIPT.replace(FIRST, FIRST + "    exit()\n"),
    "attribute": SCRIPT.replace("result = part.part", "result = part.part.__class__"),
    "unknown name": SCRIPT.replace("D_1 = 18.6", "D_1 = 18.6\nz = 1"),
    "name of another shape": SCRIPT.replace("D_1 = 18.6", "D_1 = 18.6\nDi = 1"),
    "ninth step": SCRIPT.replace("D_1 = 18.6", "D_1 = 18.6\nD_9 = 1\nl_9 = 1"),
    "name twice": SCRIPT.replace("D_1 = 18.6", "D_1 = 18.6\nD_1 = 18.6"),
    "value is a call": SCRIPT.replace("l_2 = 9.7", "l_2 = __import__('os')"),
    "value is huge": SCRIPT.replace("l_2 = 9.7", "l_2 = 10 ** 100"),
    "value missing": SCRIPT.replace("l_3 = 21.6  #", "#"),
    "one step only": "from build123d import *\nD_1 = 1\nl_1 = 1\nwith BuildPart() as part:\n" + FIRST + "result = part.part\n",
    "too many statements": SCRIPT.replace("result = part.part", "result = part.part\n" * 80),
}


@pytest.mark.parametrize("script", HOSTILE.values(), ids=HOSTILE.keys())
def test_anything_else_is_refused(script):
    assert script != SCRIPT
    with pytest.raises(ScriptRefused):
        validate(script)


@pytest.mark.parametrize("name", ["shaft", "shaft_thin"])
def test_the_bundle_of_the_exporter_passes(bundle, build, name):
    run = build(bundle(name))
    assert run.code == 0, run.failed()
    assert run.report["passed"] and run.report["outputs"] == ["ir-0001.step", "ir-0001.3mf"]


def test_a_script_that_disagrees_with_export_json_fails(bundle, build):
    copy = bundle("shaft")
    copy.script = copy.script.replace("l_2 = 9.7", "l_2 = 9.8")
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("parameters", "script matches export.json") in run.failed()


def test_a_device_mesh_with_a_shoulder_elsewhere_fails(bundle, build):
    copy = bundle("shaft")
    stl = bytearray(copy.read("ir-0001.stl"))
    moved = 0
    for triangle in range(int.from_bytes(stl[80:84], "little")):
        for corner in range(3):
            at = 84 + 50 * triangle + 12 + 12 * corner + 8
            if abs(struct.unpack_from("<f", stl, at)[0] - 14.3) < 1e-3:
                struct.pack_into("<f", stl, at, 14.35)
                moved += 1
    assert moved
    copy.write("ir-0001.stl", bytes(stl))
    run = build(copy, expected=False)
    assert run.code == 1
    assert ("device_stl", "surface on the template") in run.failed()
