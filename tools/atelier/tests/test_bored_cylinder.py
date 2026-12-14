"""The hollow cylinder (`cylinder_hollow`, `cylinder_hollow_blind`): geometry rules, the script allow-list and builds."""

import math

import numpy as np
import pytest

from atelier.allowlist import ScriptRefused, validate
from atelier.checks import Checks
from atelier.geometry import part_for
from atelier.meshes import Mesh, read_stl
from atelier.surfaces import triangles_off_the_part, vertices_off_the_bore
from atelier.verify import Verifier
from conftest import DATA

HOLLOW = "cylinder_hollow"
BLIND = "cylinder_hollow_blind"
TUBE = {"D": 31.6, "L": 47.2, "Di": 18.4}
CUP = TUBE | {"Hb": 29.8}
SCRIPT = (DATA / "tube" / "ir-0001_build123d.py").read_text()
BLIND_SCRIPT = (DATA / "cup" / "ir-0001_build123d.py").read_text()


def test_volume_and_area():
    tube, cup = part_for(HOLLOW, TUBE), part_for(BLIND, CUP)
    assert tube.volume == pytest.approx(math.pi * (15.8**2 - 9.2**2) * 47.2)
    assert tube.area == pytest.approx(2 * math.pi * (15.8 + 9.2) * 47.2 + 2 * math.pi * (15.8**2 - 9.2**2))
    assert cup.volume == pytest.approx(math.pi * (15.8**2 * 47.2 - 9.2**2 * 29.8))
    assert cup.area == pytest.approx(2 * math.pi * (15.8 * 47.2 + 9.2 * 29.8) + 2 * math.pi * 15.8**2)
    for part in (tube, cup):
        assert part.radius == 15.8 and part.lower == (-15.8, -15.8, 0) and part.upper == (15.8, 15.8, 47.2)
    assert tube.assumed == ["bore coaxial with the outside and going through (not measured)"]
    assert cup.assumed == ["bore coaxial with the outside, flat floor, open at the top face z = L (not measured)"]


@pytest.mark.parametrize("template, parameters", [
    (HOLLOW, CUP), (BLIND, TUBE), ("cylinder", TUBE), (HOLLOW, {"D": 31.6, "L": 47.2}), (BLIND, CUP | {"wall": 6.6}),
])
def test_a_parameter_set_of_another_shape_is_refused(template, parameters):
    with pytest.raises(ValueError, match="cannot have"):
        part_for(template, parameters)


@pytest.mark.parametrize("template, change, message", [
    (HOLLOW, {"Di": 31.6}, "wall"), (HOLLOW, {"Di": 31.5999}, "wall"), (HOLLOW, {"Di": 40.0}, "wall"),
    (BLIND, {"Hb": 47.2}, "floor"), (BLIND, {"Hb": 60.0}, "floor"),
    (HOLLOW, {"Di": 4e-7}, "bore"), (BLIND, {"Di": 0.0009}, "bore"), (BLIND, {"Hb": 4e-7}, "depth"),
    (HOLLOW, {"L": 4e-7}, "length"),
])
def test_impossible_sizes_are_refused(template, change, message):
    with pytest.raises(ValueError, match=message):
        part_for(template, (TUBE if template == HOLLOW else CUP) | change)


@pytest.mark.parametrize("change", [{}, {"Di": 31.59}, {"Di": 0.01}, {"L": 29.81}, {"Hb": 0.01}])
def test_probes_stay_on_their_side_of_every_surface(change):
    values = CUP | change
    r, outer, length, floor = values["Di"] / 2, values["D"] / 2, values["L"], values["L"] - values["Hb"]

    def solid(x, y, z):
        rho = math.hypot(x, y)
        return rho < outer and 0 < z < length and (rho > r or z < floor)

    part = part_for(BLIND, values)
    assert all(solid(*p) for p in part.solid), [p for p in part.solid if not solid(*p)]
    assert not any(solid(*p) for p in part.empty), [p for p in part.empty if solid(*p)]


@pytest.mark.parametrize("template, parameters", [(HOLLOW, TUBE), (BLIND, CUP)])
def test_a_triangle_off_every_face_is_noticed(template, parameters):
    part = part_for(template, parameters)
    # A flat triangle across the open mouth of the bore at mid-height lies on no face.
    across = np.array([[9.2, 0, 30], [-9.2, 0, 30], [0, 9.2, 30]], dtype=float)
    assert triangles_off_the_part(part, across, np.array([[0, 1, 2]]), 0.01) == 1
    ring = np.array([[9.2, 0, 47.2], [15.8, 0, 47.2], [15.8 * math.cos(0.05), 15.8 * math.sin(0.05), 47.2]])
    assert triangles_off_the_part(part, ring, np.array([[0, 1, 2]]), 0.01) == 0


def test_a_thin_wall_widens_the_mesh_tolerance_by_the_chord_bound_only():
    thick = Verifier(Checks(), part_for(HOLLOW, TUBE), None).mesh_tolerances()
    thin = Verifier(Checks(), part_for(HOLLOW, TUBE | {"Di": 31.4}), None).mesh_tolerances()
    assert thick == (0.002, 0.002)
    assert 0.02 < thin[0] < 0.1


def test_the_scripts_of_the_exporter_are_allowed():
    assert validate(SCRIPT)[1] == TUBE
    assert validate(BLIND_SCRIPT)[1] == CUP


BORE = "    with Locations((0, 0, -1)):\n"
CUT = "        Cylinder(Di / 2, L + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n"
HOSTILE = {
    "import": SCRIPT + "\nimport os\n",
    "open": SCRIPT.replace("result = part.part", "open('/etc/passwd')\nresult = part.part"),
    "call in a position": SCRIPT.replace("(0, 0, -1)", "(exit(), 0, -1)"),
    "builtin in a position": SCRIPT.replace("(0, 0, -1)", "(0, 0, open)"),
    "other depth": SCRIPT.replace("(0, 0, -1)", "(0, 0, -2)"),
    "bore off axis": SCRIPT.replace("(0, 0, -1)", "(1, 0, -1)"),
    "power": BLIND_SCRIPT.replace("L - Hb))", "L ** Hb))"),
    "other height": BLIND_SCRIPT.replace("Hb + 1", "Hb + 1000000000"),
    "sequence repetition": BLIND_SCRIPT.replace("Hb + 1", "[0] * 1000000000"),
    "bore dropped": SCRIPT.replace(BORE + CUT, ""),
    "bore twice": SCRIPT.replace(BORE + CUT, (BORE + CUT) * 2),
    "not subtracted": SCRIPT.replace(", mode=Mode.SUBTRACT", ""),
    "other object": SCRIPT.replace("Cylinder(Di / 2", "Sphere(Di / 2"),
    "other context": SCRIPT.replace("with Locations((0, 0, -1))", "with open((0, 0, -1))"),
    "two contexts": SCRIPT.replace("(0, 0, -1)):", "(0, 0, -1)), open('x'):"),
    "extra statement in the bore": SCRIPT.replace("result = part.part", "        exit()\nresult = part.part"),
    "attribute": SCRIPT.replace("result = part.part", "result = part.part.__class__"),
    "unknown name": SCRIPT.replace("D = 31.6", "D = 31.6\nz = 1"),
    "name twice": SCRIPT.replace("D = 31.6", "D = 31.6\nD = 31.6"),
    "value is a call": SCRIPT.replace("Di = 18.4", "Di = __import__('os')"),
    "value is huge": SCRIPT.replace("Di = 18.4", "Di = 10 ** 100"),
    "value missing": SCRIPT.replace("L = 47.2  #", "#"),
    "depth unused": SCRIPT.replace("D = 31.6", "D = 31.6\nHb = 5"),
    "depth without bore": BLIND_SCRIPT.replace("Di = 18.4  #", "#"),
    "too many statements": SCRIPT.replace("result = part.part", "result = part.part\n" * 80),
}


@pytest.mark.parametrize("name", sorted(HOSTILE))
def test_the_allow_list_refuses(name):
    assert HOSTILE[name] not in (SCRIPT, BLIND_SCRIPT), "the mutation did not apply"
    with pytest.raises(ScriptRefused):
        validate(HOSTILE[name])


@pytest.mark.parametrize("name, template", [("tube", HOLLOW), ("cup", BLIND)])
def test_the_bundle_builds_and_agrees(bundle, build, name, template):
    run = build(bundle(name))
    assert run.code == 0, run.failed()
    assert run.report["passed"] is True
    assert run.report["templateId"] == template
    assert run.report["synthetic"] is True
    assert run.report["outputs"] == ["ir-0001.step", "ir-0001.3mf"]
    assert any(c["name"] == "expected probes" for c in run.report["checks"])
    assert any("coaxial" in a for a in run.report["assumed"])


@pytest.mark.parametrize("name, parameter, old, new", [("tube", "Di", "18.4", "18"), ("cup", "Hb", "29.8", "29.5")])
def test_a_device_mesh_of_another_bore_fails(bundle, build, name, parameter, old, new):
    copy = bundle(name)
    header = copy.header
    next(p for p in header["model"]["parameters"] if p["name"] == parameter)["valueMm"] = float(new)
    copy.write_header(header)
    copy.script = copy.script.replace(f"{parameter} = {old}", f"{parameter} = {new}")
    run = build(copy, expected=False)
    assert run.code != 0
    assert {"device_stl", "device_3mf"} <= {subject for subject, _ in run.failed()}
    assert "brep" not in {subject for subject, _ in run.failed()}


def test_the_computer_geometry_of_a_thin_walled_cup_agrees(bundle, build):
    """A 0.05 mm wall and floor: only the device meshes, still those of the thick cup, disagree."""
    values = {"D": 31.6, "L": 47.2, "Di": 31.5, "Hb": 47.15}
    copy = bundle("cup")
    header = copy.header
    for parameter in header["model"]["parameters"]:
        parameter["valueMm"] = values[parameter["name"]]
    copy.write_header(header)
    copy.script = copy.script.replace("Di = 18.4", "Di = 31.5").replace("Hb = 29.8", "Hb = 47.15")
    run = build(copy, expected=False)
    assert {subject for subject, _ in run.failed()} == {"device_stl", "device_3mf"}, run.failed()


def _resized(copy, values: dict[str, float]):
    """The bundle with other sizes: export.json as written, the script rounded to six decimals as the exporter does."""
    header = copy.header
    for parameter in header["model"]["parameters"]:
        parameter["valueMm"] = values[parameter["name"]]
    copy.write_header(header)
    script = copy.script
    for name, value in values.items():
        old = f"{name} = {TUBE.get(name, CUP.get(name))}  #"
        assert old in script
        script = script.replace(old, f"{name} = {round(value, 6)}  #")
    copy.script = script
    return copy


@pytest.mark.parametrize("name, values", [
    # Nine decimals in export.json, six in the script: the wall is 0.098 mm, then 0.0012 mm.
    ("tube", {"D": 31.603333333, "L": 47.2, "Di": 31.406666667}),
    ("tube", {"D": 31.6, "L": 47.2, "Di": 31.5976}),
    ("tube", {"D": 31.6, "L": 47.2, "Di": 31.598}),
    ("cup", {"D": 31.603333333, "L": 47.203333333, "Di": 31.600933333, "Hb": 47.201933333}),
])
def test_the_computer_geometry_of_a_very_thin_wall_agrees(bundle, build, name, values):
    """Only the device meshes, still those of the thick part, disagree."""
    run = build(_resized(bundle(name), values), expected=False)
    assert {subject for subject, _ in run.failed()} == {"device_stl", "device_3mf"}, run.failed()


def test_an_inward_wound_mesh_fails_however_thin_the_wall():
    part = part_for(HOLLOW, TUBE | {"Di": 31.5976})
    mesh = read_stl((DATA / "tube" / "ir-0001.stl").read_bytes())
    checks = Checks()
    verifier = Verifier(checks, part, None)
    assert max(verifier.mesh_tolerances()) <= 0.5
    verifier.mesh("inward", Mesh(mesh.vertices, mesh.triangles[:, ::-1]), True)
    assert ("inward", "wound outwards") in {(c["subject"], c["name"]) for c in checks.results if not c["passed"]}


def _ring_mesh(outer: float, inner: float, length: float, floor: float = 0.0, n: int = 180) -> Mesh:
    """A bored cylinder as the exporter meshes it: every ring is the same polygon."""
    meridian = [(0, 0), (outer, 0), (outer, length), (inner, length), (inner, floor), (0, floor)] if floor else [
        (inner, 0), (outer, 0), (outer, length), (inner, length)]
    angles = 2 * np.pi * np.arange(n) / n
    vertices, rings, triangles = [], [], []
    for radius, z in meridian:
        start = len(vertices)
        vertices += [(radius * math.cos(a), radius * math.sin(a), z) for a in (angles if radius else angles[:1])]
        rings.append([start + (k if radius else 0) for k in range(n)])
    for i, (a, b) in enumerate(zip(rings, rings[1:] + rings[:1])):
        for k in range(n):
            following = (k + 1) % n
            if meridian[i][0]:
                triangles.append((a[k], a[following], b[following]))
            if meridian[(i + 1) % len(meridian)][0]:
                triangles.append((a[k], b[following], b[k]))
    return Mesh(np.array(vertices, dtype=float), np.array(triangles))


def _failed_names(template: str, parameters: dict[str, float], mesh: Mesh) -> set[str]:
    checks = Checks()
    Verifier(checks, part_for(template, parameters), None).mesh("mesh", mesh, mesh.is_manifold_and_oriented())
    return {c["name"] for c in checks.results if not c["passed"]}


@pytest.mark.parametrize("template, parameters, wrong", [
    (HOLLOW, TUBE | {"Di": 31.5976}, {"inner": 15.7983}),
    (BLIND, CUP | {"Hb": 47.1988}, {"floor": 0.0017}),
    (HOLLOW, TUBE, {"inner": 9.18}),
])
def test_a_mesh_with_another_wall_or_floor_fails(template, parameters, wrong):
    sizes = {"outer": parameters["D"] / 2, "inner": parameters["Di"] / 2, "length": parameters["L"],
             "floor": parameters["L"] - parameters["Hb"] if "Hb" in parameters else 0.0}
    assert _failed_names(template, parameters, _ring_mesh(**sizes)) == set()
    assert "vertices on the walls and levels" in _failed_names(template, parameters, _ring_mesh(**sizes | wrong))


def test_walls_that_cross_between_their_vertices_fail():
    """One corner of the bore turned half a segment: still on its circle, but outside the chord of the outer wall."""
    sizes = {"outer": 15.8, "inner": 15.799, "length": 47.2}
    mesh = _ring_mesh(**sizes)
    vertices = mesh.vertices.copy()
    moved = math.radians(2 * 22 + 1)
    for level in (0, 47.2):
        index = np.flatnonzero(np.isclose(np.hypot(vertices[:, 0], vertices[:, 1]), 15.799)
                               & np.isclose(np.arctan2(vertices[:, 1], vertices[:, 0]), math.radians(44))
                               & (vertices[:, 2] == level))
        assert len(index) == 1
        vertices[index, :2] = 15.799 * math.cos(moved), 15.799 * math.sin(moved)
    parameters = TUBE | {"Di": 31.598}
    assert _failed_names(HOLLOW, parameters, mesh) == set()
    assert "walls apart" in _failed_names(HOLLOW, parameters, Mesh(vertices, mesh.triangles))


@pytest.mark.parametrize("name, values", [
    ("cup", CUP | {"Hb": 0.001}),
    ("tube", TUBE | {"Di": 0.001}),
])
def test_the_computer_geometry_of_a_very_small_bore_agrees(bundle, build, name, values):
    run = build(_resized(bundle(name), values), expected=False)
    assert {subject for subject, _ in run.failed()} == {"device_stl", "device_3mf"}, run.failed()


def test_single_precision_coordinates_of_a_large_thin_tube_pass():
    mesh = _ring_mesh(4096.001, 4096.0, 47.2, n=2012)
    rounded = Mesh(mesh.vertices.astype(np.float32).astype(float), mesh.triangles)
    part = part_for(HOLLOW, {"D": 8192.002, "L": 47.2, "Di": 8192.0})
    assert vertices_off_the_bore(part, rounded.vertices, rounded.triangles, 0.01) == 0
