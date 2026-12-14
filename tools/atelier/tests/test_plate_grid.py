"""The hole-grid plate (`rect_plate_hole_grid`): geometry rules, the script allow-list and whole builds."""

import json
import math

import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.bundle import BundleRefused, load
from atelier.checks import Checks
from atelier.geometry import CHORD_TOL_MM, part_for
from atelier.verify import Verifier
from conftest import DATA

TEMPLATE = "rect_plate_hole_grid"
TIED = json.loads((DATA / "grid" / "export.json").read_text())["model"]["parameters"]
FREE = json.loads((DATA / "grid_free" / "export.json").read_text())["model"]["parameters"]
TIED = {p["name"]: p["valueMm"] for p in TIED}
FREE = {p["name"]: p["valueMm"] for p in FREE}
SCRIPT = (DATA / "grid" / "ir-0001_build123d.py").read_text()
FREE_SCRIPT = (DATA / "grid_free" / "ir-0001_build123d.py").read_text()


def test_volume_and_area_of_the_tied_grid():
    part = part_for(TEMPLATE, TIED, (3, 2))
    holes = 6 * math.pi * 2.35**2
    assert part.volume == pytest.approx((84.6 * 46.2 - holes) * 3.4)
    box = 2 * (84.6 * 46.2 + 84.6 * 3.4 + 46.2 * 3.4)
    assert part.area == pytest.approx(box + 6 * 2 * math.pi * 2.35 * 3.4 - 2 * holes)
    assert part.radius == 2.35 and len(part.bores) == 6 and (71.3, 36.1) in [(round(x, 6), round(y, 6)) for x, y, _ in part.bores]


def test_every_hole_keeps_its_own_radius():
    part = part_for(TEMPLATE, FREE, (2, 3))
    assert [r for _, _, r in part.bores] == [2, 3, 2.5, 3.5, 1.5, 4]
    assert part.radius == 4
    assert part.volume == pytest.approx((70 * 66 - math.pi * (4 + 9 + 6.25 + 12.25 + 2.25 + 16)) * 3)


@pytest.mark.parametrize("name", sorted(TIED.keys() - {"L", "W", "T"}))
def test_a_grid_value_that_disagrees_with_the_holes_is_refused(name):
    with pytest.raises(ValueError, match="disagree"):
        part_for(TEMPLATE, TIED | {name: TIED[name] + 0.01}, (3, 2))


@pytest.mark.parametrize("name", ["x_3_0", "d_0_2", "px"])
def test_a_parameter_without_geometry_is_refused(name):
    with pytest.raises(ValueError):
        part_for(TEMPLATE, TIED | {name: 5.0}, (3, 2))


@pytest.mark.parametrize("name", ["T", "x_1_0", "d_0_1", "sx", "sy"])
def test_a_missing_parameter_is_refused(name):
    with pytest.raises(ValueError):
        part_for(TEMPLATE, {k: v for k, v in TIED.items() if k != name}, (3, 2))


@pytest.mark.parametrize("change", [{"d_0_0": 60.0}, {"x_1_0": 10.0, "y_1_0": 8.0}, {"W": 58.0}])
def test_holes_that_leave_the_plate_or_overlap_are_refused(change):
    with pytest.raises(ValueError, match="inside|overlap"):
        part_for(TEMPLATE, FREE | change, (2, 3))


@pytest.mark.parametrize("grid", [None, (3, 3), (2, 2), (7, 1), (0, 2)])
def test_a_wrong_grid_size_is_refused(grid):
    with pytest.raises(ValueError):
        part_for(TEMPLATE, TIED, grid)


@pytest.mark.parametrize("nx", [None, "7 (CONFIRMED_BY_USER)", "3x (CONFIRMED_BY_USER)", 3])
def test_a_bundle_without_a_usable_grid_size_is_refused(bundle, nx):
    copy = bundle("grid")
    header = copy.header
    if nx is None:
        del header["model"]["discrete"]["nx"]
    else:
        header["model"]["discrete"]["nx"] = nx
    copy.write_header(header)
    with pytest.raises(BundleRefused, match="grid"):
        load(copy.path)


@pytest.mark.parametrize("name, size, refused", [("grid", 32, False), ("grid", 65, True), ("plate", 32, True)])
def test_only_a_hole_grid_may_have_the_larger_script(bundle, name, size, refused):
    copy = bundle(name)
    copy.script = copy.script + "#" * (size * 1024)
    if refused:
        with pytest.raises(BundleRefused):
            load(copy.path)
    else:
        load(copy.path)


def test_a_script_of_the_largest_grid_is_allowed():
    """36 holes: the most statements and bytes a grid script can have."""
    names = {"L": 200, "W": 200, "T": 3, "d": 5, "ex": 8, "ey": 7, "sx": 14, "sy": 13}
    for j in range(6):
        for i in range(6):
            names |= {f"x_{i}_{j}": 8 + 14 * i, f"y_{i}_{j}": 7 + 13 * j, f"d_{i}_{j}": 5}

    def at(edge, pitch, k):
        return edge if k == 0 else f"{edge} + {pitch}" if k == 1 else f"{edge} + {k} * {pitch}"

    align = "align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT"
    holes = "".join(
        f"    with Locations(({at('ex', 'sx', i)}, {at('ey', 'sy', j)}, -1)):\n        Cylinder(d / 2, T + 2, {align})\n"
        for j in range(6) for i in range(6)
    )
    script = (
        "from build123d import *\n" + "".join(f"{n} = {v}\n" for n, v in names.items())
        + "with BuildPart() as part:\n    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n" + holes
        + "result = part.part\n"
    )
    assert validate(script)[1] == names


ONE_HOLE = "    with Locations((ex + sx, ey, -1)):\n        Cylinder(d / 2, T + 2,"
HOSTILE = {
    "import": SCRIPT + "\nimport os\n",
    "open": SCRIPT.replace("result = part.part", "open('/etc/passwd')\nresult = part.part"),
    "call in a position": SCRIPT.replace("(ex + sx, ey, -1)", "(exit(), ey, -1)"),
    "builtin in a position": SCRIPT.replace("(ex + sx, ey, -1)", "(open, ey, -1)"),
    "other factor": SCRIPT.replace("ex + 2 * sx, ey, -1", "ex + 1000000000 * sx, ey, -1"),
    "power": SCRIPT.replace("ex + 2 * sx, ey, -1", "ex + 2 ** sx, ey, -1"),
    "sequence repetition": SCRIPT.replace("ex + 2 * sx, ey, -1", "ex + [0] * 1000000000, ey, -1"),
    "other depth": SCRIPT.replace("(ex, ey, -1)", "(ex, ey, -2)"),
    "a hole dropped": SCRIPT[: SCRIPT.index(ONE_HOLE)] + SCRIPT[SCRIPT.index("    with Locations((ex + 2 * sx, ey, -1))") :],
    "a hole twice": SCRIPT.replace(ONE_HOLE, "    with Locations((ex, ey, -1)):\n        Cylinder(d / 2, T + 2,"),
    "own diameter beside the shared one": SCRIPT.replace("Cylinder(d / 2", "Cylinder(d_0_0 / 2", 1),
    "not subtracted": SCRIPT.replace(", mode=Mode.SUBTRACT", "", 1),
    "other object": SCRIPT.replace("Cylinder(d / 2", "Sphere(d / 2", 1),
    "other context": SCRIPT.replace("with Locations((ex, ey, -1))", "with open((ex, ey, -1))"),
    "two contexts": SCRIPT.replace("with Locations((ex, ey, -1)):", "with Locations((ex, ey, -1)), open('x'):"),
    "extra statement in a hole": SCRIPT.replace("result = part.part", "        exit()\nresult = part.part"),
    "attribute": SCRIPT.replace("result = part.part", "result = part.part.__class__"),
    "unknown name": SCRIPT.replace("L = 84.6", "L = 84.6\nz_0_0 = 1"),
    "index out of range": SCRIPT.replace("L = 84.6", "L = 84.6\nx_6_0 = 1"),
    "name twice": SCRIPT.replace("L = 84.6", "L = 84.6\nL = 84.6"),
    "value is a call": SCRIPT.replace("L = 84.6", "L = __import__('os')"),
    "value is huge": SCRIPT.replace("L = 84.6", "L = 10 ** 100"),
    "pitch without an edge": FREE_SCRIPT.replace("L = 70", "L = 70\nsx = 5"),
    "relaxed hole moved": FREE_SCRIPT.replace("(x_1_0, y_1_0, -1)", "(x_0_0, y_1_0, -1)"),
    "too many statements": SCRIPT.replace("result = part.part", "result = part.part\n" * 300),
}


@pytest.mark.parametrize("name", sorted(HOSTILE))
def test_the_allow_list_refuses(name):
    assert HOSTILE[name] not in (SCRIPT, FREE_SCRIPT), "the mutation did not apply"
    with pytest.raises(ScriptRefused):
        validate(HOSTILE[name])


@pytest.mark.parametrize("name", ["grid", "grid_free"])
def test_the_bundle_builds_and_agrees(bundle, build, name):
    run = build(bundle(name))
    assert run.code == 0, run.failed()
    assert run.report["passed"] is True
    assert run.report["templateId"] == TEMPLATE
    assert run.report["synthetic"] is True
    assert run.report["outputs"] == ["ir-0001.step", "ir-0001.3mf"]
    assert any(c["name"] == "expected probes" for c in run.report["checks"])


def test_a_device_mesh_with_another_diameter_fails(bundle, build):
    copy = bundle("grid_free")
    header = copy.header
    for parameter in header["model"]["parameters"]:
        if parameter["name"] == "d_1_1":
            parameter["valueMm"] = 6.5
    copy.write_header(header)
    copy.script = copy.script.replace("d_1_1 = 7", "d_1_1 = 6.5")
    run = build(copy, expected=False)
    assert run.code != 0
    assert {"device_stl", "device_3mf"} <= {subject for subject, _ in run.failed()}
    assert "brep" not in {subject for subject, _ in run.failed()}


@pytest.mark.parametrize("change", [{"x_0_0": 2.01}, {"x_0_0": 51.99, "y_0_0": 9.5}])
def test_probes_stay_inside_a_thin_web(change):
    """A web thinner than the usual probe offset: no probe may leave the plate or fall into the next hole."""
    part = part_for(TEMPLATE, FREE | change, (2, 3))
    length, width, _ = part.upper
    for x, y, z in part.solid:
        assert 0 < x < length and 0 < y < width, (x, y, z)
        assert all(math.hypot(x - u, y - v) > r for u, v, r in part.bores), (x, y, z)


def _polygon_area(part, thickness: float) -> float:
    """The area of a mesh of `part`, its holes as the inscribed polygons the exporter makes."""
    area = part.area
    for _, _, r in part.bores:
        n = math.ceil((max(8, math.ceil(math.pi / math.acos(1 - CHORD_TOL_MM / r))) if CHORD_TOL_MM < r else 8) / 4) * 4
        area -= 2 * math.pi * r * thickness - 2 * n * r * math.sin(math.pi / n) * thickness
        area += 2 * (math.pi * r * r - n / 2 * r * r * math.sin(2 * math.pi / n))
    return area


@pytest.mark.parametrize("diameter", [0.018, 0.08, 0.5, 5.0])
def test_the_area_of_a_mesh_of_small_holes_is_within_the_tolerance(diameter):
    values = {"L": 6, "W": 6, "T": 3}
    for j in range(6):
        for i in range(6):
            values |= {f"x_{i}_{j}": 0.5 + i, f"y_{i}_{j}": 0.5 + j, f"d_{i}_{j}": min(diameter, 0.9)}
    part = part_for(TEMPLATE, values, (6, 6))
    _, area_tolerance = Verifier(Checks(), part, None).mesh_tolerances()
    assert abs(_polygon_area(part, 3) - part.area) <= area_tolerance * part.area
    assert area_tolerance < 0.02


@pytest.mark.parametrize("diameter", [0.018, 0.002])
def test_probes_stay_inside_a_hole_smaller_than_the_probe_offset(diameter):
    part = part_for(TEMPLATE, {"L": 10, "W": 10, "T": 1, "x_0_0": 5, "y_0_0": 5, "d_0_0": diameter}, (1, 1))
    inside = [(x, y) for x, y, z in part.empty if 0 < x < 10 and 0 < y < 10 and 0 < z < 1]
    assert len(inside) == 5 and all(math.hypot(x - 5, y - 5) < diameter / 2 for x, y in inside)


def test_the_thinnest_web_survives_the_rounding_of_export_json():
    """The exporter accepts L = 10.0000000004 with this web; export.json carries nine decimals."""
    part_for(TEMPLATE, {"L": 10, "W": 10, "T": 1, "x_0_0": 8.999, "y_0_0": 5, "d_0_0": 2}, (1, 1))


def test_probes_stay_inside_a_plate_thinner_than_the_probe_offset():
    part = part_for(TEMPLATE, {"L": 10, "W": 10, "T": 0.01, "x_0_0": 5, "y_0_0": 5, "d_0_0": 2}, (1, 1))
    assert all(0 < z < 0.01 for _, _, z in part.solid)
